'use strict'
// The bots as a group: decides when they stop playing to trade, and runs the trades between them
// with NeoEssentials money: /worth and /sell, items handed over and paid with /pay, an /ah listing
// bought by another bot, and a sign shop. Everything goes to logs/trades.log as well.
const { Vec3 } = require('vec3')
const { makeLogger, sleep } = require('./util')

// What a bot asks per item when it hands items over; any item not listed costs 1.
const UNIT_PRICE = { coal: 2, raw_iron: 5, iron_ingot: 8, cobblestone: 0.5, cobbled_deepslate: 0.5, diamond: 40 }
const GIVE_ORDER = ['coal', 'raw_iron', 'iron_ingot', 'cobblestone', 'cobbled_deepslate']
// The test server has sell prices for diamond and amethyst only; the rest is asked for, too.
const SELL_ORDER = ['diamond', 'amethyst_shard', 'cobblestone', 'cobbled_deepslate', 'coal', 'raw_iron', 'iron_ingot', 'dirt', 'andesite', 'diorite', 'granite']
const AH_ORDER = ['coal', 'raw_iron', 'iron_ingot', 'cobblestone', 'cobbled_deepslate']

class Team {
  constructor (opts) {
    this.opts = opts
    this.players = []
    this.log = makeLogger('trades')
    this.started = Date.now()
    this.trading = false
    this.rounds = 0
    this.forced = false
    this.results = []
  }

  add (p) { this.players.push(p) }

  holdFor () { return this.trading }

  requestTrade (name) {
    this.log(`${name} asked for a trade round now`)
    this.forced = true
  }

  online () { return this.players.filter(p => p.connected && p.bot && p.bot.entity) }

  role (word, fallbackIndex) {
    const on = this.online()
    return on.find(p => p.name.toLowerCase().includes(word)) || on[fallbackIndex < 0 ? on.length + fallbackIndex : fallbackIndex]
  }

  /** Checked every 10 seconds: start a trade round when everybody is ready, or when time is up. */
  tick () {
    if (this.trading) return
    const on = this.online()
    if (on.length < 2) return
    const minutes = (Date.now() - this.started) / 60000
    const allReady = on.every(p => p.readyToTrade())
    const due = this.rounds === 0 && (allReady || minutes >= this.opts.tradeAfter)
    if (due || this.forced) {
      this.forced = false
      this.runRound(allReady ? 'every bot is ready' : (due ? `${this.opts.tradeAfter} minutes passed` : 'asked for'))
        .catch(e => this.log('trade round failed: ' + (e.stack || e.message)))
    }
  }

  async runRound (why) {
    this.trading = true
    this.rounds++
    this.log(`=== trade round ${this.rounds} starts (${why}) ===`)
    try {
      for (const p of this.online()) p.interrupt('trading')
      const settled = await this.waitIdle(120000)
      if (!settled) this.log('not every bot stopped within 2 minutes; trading anyway')
      for (const p of this.online()) p.stillOk = true
      const seller = this.role('seller', -1)
      const buyer = this.role('buyer', 0)
      const friend = this.online().find(p => p !== seller && p !== buyer)
      this.log(`roles: seller ${seller.name}, buyer ${buyer.name}${friend ? ', friend ' + friend.name : ''}`)
      for (const p of this.online()) this.log(`${p.name} before: ${JSON.stringify(p.status())}`)

      await this.balances('before')
      // Trade in the open: the seller goes up to the surface with /top first.
      await this.step(`${seller.name} goes up with /top`, async () => {
        const r = await seller.cmd('/top', /top|Teleport|surface|already|Unknown|permission|wait/i, 8000)
        await sleep(4000)
        return r && !/Unknown|permission/i.test(r) ? `${r} (now at ${seller.posText()})` : null
      })
      for (const p of this.online()) await this.step(`/sell by ${p.name}`, () => this.sellSomething(p))
      await this.step(`${buyer.name} meets ${seller.name}`, () => this.meet(buyer, seller))
      if (friend) await this.step(`${friend.name} meets ${seller.name}`, () => this.meet(friend, seller))
      await this.step(`${seller.name} hands items to ${buyer.name} for /pay`, () => this.handOver(seller, buyer))
      if (friend) await this.step(`${friend.name} hands items to ${seller.name} for /pay`, () => this.handOver(friend, seller))
      await this.step(`/ah: ${seller.name} lists, ${buyer.name} buys`, () => this.auction(seller, buyer))
      if (friend) await this.step(`/ah: ${friend.name} lists, ${seller.name} buys`, () => this.auction(friend, seller))
      // The sign shop is run by whoever has the most stone to sell; another bot buys.
      const stone = p => Math.max(p.count('cobblestone'), p.count('cobbled_deepslate'), p.count('coal'))
      const owner = [...this.online()].sort((a, b) => stone(b) - stone(a))[0]
      const customer = owner === buyer ? seller : buyer
      const helper = this.online().find(p => p !== owner && p !== customer)
      await this.step(`sign shop: ${owner.name} sells, ${customer.name} buys`, () => this.signShop(owner, customer, helper))
      await this.balances('after')
      this.log('results: ' + JSON.stringify(this.results))
    } finally {
      for (const p of this.players) {
        p.stillOk = false
        p.needsRtp = true // they met at spawn or at one bot: spread out again
        try { p.closeMenu() } catch (e) { /* not online */ }
      }
      this.trading = false
      this.log(`=== trade round ${this.rounds} over; back to playing ===`)
    }
  }

  async step (what, fn) {
    this.log(`-- ${what}`)
    try {
      const r = await fn()
      this.results.push({ what, ok: !!r, detail: r || null })
      this.log(`   ${r ? 'OK' : 'NOT DONE'}${r && typeof r === 'string' ? ': ' + r : ''}`)
    } catch (e) {
      this.results.push({ what, ok: false, detail: e.message })
      this.log(`   FAILED: ${e.message}`)
    }
  }

  async waitIdle (ms) {
    const end = Date.now() + ms
    while (Date.now() < end) {
      if (this.online().every(p => p.idle)) return true
      await sleep(1000)
    }
    return false
  }

  async balances (when) {
    for (const p of this.online()) {
      const r = await p.cmd('/balance', /balance|\$|[0-9]+\.[0-9]{2}/i, 6000)
      this.log(`${p.name} balance ${when}: ${r}`)
    }
  }

  // ------------------------------------------------------------- /worth and /sell

  async sellSomething (p) {
    const names = SELL_ORDER.filter(n => p.count(n) > 0)
    for (const it of p.bot.inventory.items()) if (/_log$/.test(it.name) && !names.includes(it.name)) names.push(it.name)
    for (const name of names.slice(0, 6)) {
      const worth = await p.cmd(`/worth ${name}`, /worth|No sell price|Unknown item/i, 6000)
      if (!worth || !/is worth/i.test(worth)) continue
      const n = Math.min(p.count(name), name === 'cobblestone' ? 8 : name === 'diamond' ? 1 : 2)
      const sold = await p.cmd(`/sell ${name} ${n}`, /Sold|No sell price|not have|cannot|stopped|changed|Usage|too much|database/i, 8000)
      if (sold && /\bSold\b/.test(sold)) return `${worth} | ${sold}`
      this.log(`${p.name}: /sell ${name} answered: ${sold}`)
    }
    return null
  }

  // ------------------------------------------------------------- meeting

  near (a, b, d = 6) {
    return a.bot.entity.position.distanceTo(b.bot.entity.position) <= d
  }

  async meet (a, host) {
    if (this.near(a, host)) return 'already together'
    const asked = host.waitFor(new RegExp(a.name + '.*wants', 'i'), 10000)
    const sent = await a.cmd(`/tpa ${host.name}`, /sent|cooldown|cannot|not available|already|not accepting|Unknown|permission/i, 8000)
    if (sent && /sent/i.test(sent) && (await asked)) {
      await sleep(500)
      await host.cmd('/tpaccept', /accept|teleport|no pending|none pending|Unknown|Incorrect/i, 6000)
      if (await a.waitUntil(() => this.near(a, host), 20000)) {
        await sleep(2000)
        return `/tpa worked, ${a.name} at ${a.posText()}`
      }
      this.log(`${a.name} did not arrive after /tpaccept (answer to /tpa: ${sent})`)
    } else {
      this.log(`/tpa did not work: ${sent}`)
    }
    // Fallback: both go to spawn.
    for (const p of [a, host]) await p.cmd('/spawn', /spawn|Teleport|wait|cooldown/i, 8000)
    await sleep(6000)
    if (this.near(a, host, 12)) {
      await a.walkTo(host.bot.entity.position, 2, 20000).catch(() => {})
      return 'met at /spawn'
    }
    return null
  }

  // ------------------------------------------------------------- hand over items, pay with /pay

  async handOver (giver, receiver) {
    if (!this.near(giver, receiver, 8)) await this.meet(giver, receiver)
    const name = GIVE_ORDER.find(n => giver.count(n) >= 2) ||
      (giver.bot.inventory.items().find(i => /_log$/.test(i.name)) || {}).name
    if (!name) return null
    const n = Math.min(4, giver.count(name))
    // Anybody else steps aside, so nobody else picks the items up.
    for (const other of this.online()) {
      if (other === giver || other === receiver) continue
      const p = receiver.bot.entity.position
      await other.walkTo(p.offset(6, 0, 0), 2, 10000).catch(() => other.walkTo(p.offset(-6, 0, 0), 2, 10000).catch(() => {}))
    }
    const before = receiver.count(name)
    await giver.walkTo(receiver.bot.entity.position, 2, 15000).catch(() => {})
    await giver.tossToward(receiver.bot.entity.position, name, n)
    let got = 0
    const end = Date.now() + 15000
    while (Date.now() < end) {
      got = receiver.count(name) - before
      if (got >= n) break
      await receiver.pickupNearby(6).catch(() => {})
      await sleep(500)
    }
    if (got <= 0) {
      this.log(`${receiver.name} did not pick up the ${name}`)
      return null
    }
    const amount = Math.round(got * (UNIT_PRICE[name] || 1) * 100) / 100
    receiver.log(`got ${got} ${name} from ${giver.name}; paying ${amount}`)
    const told = giver.waitFor(new RegExp('Received .*' + receiver.name, 'i'), 10000)
    const paid = await receiver.cmd(`/pay ${giver.name} ${amount}`, /Paid|not enough|not found|not accepting|exceeds|cannot|bad|amount/i, 8000)
    const heard = await told
    if (paid && /Paid \$/.test(paid)) return `${got} ${name}; ${receiver.name}: "${paid}"; ${giver.name}: "${heard}"`
    return null
  }

  // ------------------------------------------------------------- auction house

  async auction (seller, buyer) {
    const name = AH_ORDER.find(n => seller.count(n) > 0) ||
      (seller.bot.inventory.items().find(i => /_log$|_planks$/.test(i.name)) || {}).name
    if (!name) return null
    // List the smallest stack of that item.
    const stacks = seller.bot.inventory.items().filter(i => i.name === name).sort((a, b) => a.count - b.count)
    await seller.bot.equip(stacks[0], 'hand')
    const price = 10
    const listed = await seller.cmd(`/ah sell ${price}`, /Listed|must hold|maximum|can't|Failed|between|fee/i, 8000)
    if (!listed || !/Listed/i.test(listed)) return null
    const id = (listed.match(/ID: *(\d+)/) || [])[1]
    await sleep(1000)
    const soldNotice = seller.waitFor(/sold to/i, 20000)
    let win
    try {
      win = await buyer.openMenu('/ah')
    } catch (e) {
      this.log(`${buyer.name}: /ah did not open: ${e.message}`)
      return null
    }
    const items = win.slots.slice(0, 45)
    let slot = -1
    items.forEach((it, i) => {
      if (slot < 0 && it && it.name === name && buyer.loreText(it).includes(seller.name)) slot = i
    })
    buyer.log(`/ah shows ${items.filter(Boolean).length} lots; ${seller.name}'s ${name} is in slot ${slot}`)
    if (slot < 0) {
      for (const [i, it] of items.entries()) if (it) buyer.log(`   slot ${i}: ${it.name} x${it.count} ${buyer.loreText(it)}`)
      buyer.closeMenu()
      return null
    }
    let lot
    try {
      lot = await buyer.clickForMenu(slot)
    } catch (e) {
      buyer.closeMenu()
      return null
    }
    buyer.log(`lot menu "${buyer.windowTitle(lot)}": button ${lot.slots[4] ? lot.slots[4].name : 'none'}`)
    const answer = buyer.waitFor(/Purchased|failed|enough|no longer|own listing|could not confirm/i, 8000)
    await buyer.bot.clickWindow(4, 0, 0)
    const bought = await answer
    await sleep(1000)
    buyer.closeMenu()
    const notice = await soldNotice
    if (bought && /Purchased/i.test(bought)) return `lot ${id}: ${listed} | ${buyer.name}: "${bought}" | ${seller.name}: "${notice}"`
    return null
  }

  // ------------------------------------------------------------- sign shop

  async signShop (seller, buyer, helper) {
    const sellName = ['cobblestone', 'cobbled_deepslate', 'coal'].find(n => seller.count(n) >= 8)
    if (!sellName) { this.log(`${seller.name} has nothing to stock a shop with`); return null }
    // Wood: chest 8 planks, sign 6 planks and a stick, table 4 if needed.
    const woodNeeded = 20
    const wood = p => p.countLogs() * 4 + p.countPlanks()
    for (const giver of [buyer, helper].filter(Boolean)) {
      if (wood(seller) >= woodNeeded) break
      const log = giver.bot.inventory.items().find(i => /_log$/.test(i.name))
      if (log) {
        const n = Math.min(log.count, Math.ceil((woodNeeded - wood(seller)) / 4))
        await giver.walkTo(seller.bot.entity.position, 2, 15000).catch(() => {})
        await giver.tossToward(seller.bot.entity.position, log.name, n)
        await sleep(1500)
        await seller.pickupNearby(5)
      }
    }
    if (!seller.count('chest') || !seller.bot.inventory.items().some(i => /_sign$/.test(i.name))) {
      if (wood(seller) < 15) { this.log(`${seller.name} has not enough wood for a chest and a sign (${wood(seller)} planks worth)`); return null }
      // A chest needs 8 planks of one kind, a sign 6 of one kind and a stick.
      await seller.ensureSticks(1)
      const table = await seller.ensureTable()
      if (!seller.count('chest')) {
        if (!(await seller.ensureSamePlanks(8))) { this.log('not 8 planks of one kind for a chest'); return null }
        await seller.craft('chest', 1, table)
      }
      if (!seller.bot.inventory.items().some(i => /_sign$/.test(i.name))) {
        const kind = await seller.ensureSamePlanks(6)
        if (!kind) { this.log('not 6 planks of one kind for a sign'); return null }
        await seller.craft(kind.replace(/_planks$/, '_sign'), 1, table)
      }
      await seller.pickUp(table)
    }
    const chest = await seller.placeNear('chest', true)
    seller.expectWindow = true
    try {
      const box = await seller.bot.openContainer(chest)
      await box.deposit(seller.itemId(sellName), null, 8)
      box.close()
    } finally {
      seller.expectWindow = false
    }
    seller.log(`put 8 ${sellName} in the chest at ${chest.position}`)
    const sign = await this.placeSignBeside(seller, chest)
    if (!sign) return null
    const created = seller.waitFor(/Shop created|No chest|can't|cannot|not allowed|permission|Unknown item|price/i, 8000)
    seller.bot.updateSign(sign, `\n4\nB 2\n${sellName}`)
    seller.log(`wrote the sign at ${sign.position}: "" / 4 / B 2 / ${sellName}`)
    const answer = await created
    if (!answer || !/Shop created/i.test(answer)) { this.log(`the shop was not made: ${answer}`); return null }
    await sleep(1500)
    await buyer.walkTo(sign.position, 2, 30000).catch(e => this.log(`${buyer.name} could not walk to the sign: ${e.message}`))
    const before = buyer.count(sellName)
    const bought = buyer.waitFor(/You bought|enough money|not ready|stock|empty|cannot|can't|wait/i, 8000)
    await buyer.bot.lookAt(sign.position.offset(0.5, 0.5, 0.5), true)
    await buyer.bot.activateBlock(buyer.bot.blockAt(sign.position))
    const answer2 = await bought
    await sleep(1500)
    const got = buyer.count(sellName) - before
    if (answer2 && /You bought/i.test(answer2)) return `shop at ${sign.position}: "${answer}" | ${buyer.name}: "${answer2}", got ${got} ${sellName}`
    return null
  }

  async placeSignBeside (p, chest) {
    const bot = p.bot
    const sign = bot.inventory.items().find(i => /_sign$/.test(i.name))
    if (!sign) return null
    for (const [dx, dz] of [[1, 0], [-1, 0], [0, 1], [0, -1]]) {
      const target = chest.position.offset(dx, 0, dz)
      const here = bot.blockAt(target)
      const below = bot.blockAt(target.offset(0, -1, 0))
      if (!here || here.boundingBox !== 'empty' || /water|lava/.test(here.name)) continue
      if (!below || below.boundingBox !== 'block') continue
      const feet = bot.entity.position.floored()
      if (feet.equals(target) || feet.offset(0, 1, 0).equals(target)) continue
      try {
        await bot.equip(sign, 'hand')
        await bot.lookAt(target.offset(0.5, 0.2, 0.5), true)
        await bot.placeBlock(below, new Vec3(0, 1, 0))
        const placed = bot.blockAt(target)
        if (placed && /_sign$/.test(placed.name)) { p.log(`placed ${placed.name} at ${target}`); return placed }
      } catch (e) {
        p.log(`placing the sign at ${target} failed: ${e.message}`)
      }
    }
    return null
  }
}

module.exports = { Team }
