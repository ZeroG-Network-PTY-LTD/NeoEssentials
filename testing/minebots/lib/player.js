'use strict'
// One bot that plays survival: /rtp out of spawn, wood, crafting table and tools, stone tools,
// iron (mined and smelted), then strip mining for diamonds. It eats, fights back, respawns after
// death and writes what it does to logs/<name>.log. Trading is run by team.js, which pauses the
// bot's own plan while it trades.
const fs = require('fs')
const path = require('path')
const mineflayer = require('mineflayer')
const { pathfinder, Movements, goals } = require('mineflayer-pathfinder')
const collectBlock = require('mineflayer-collectblock').plugin
const toolPlugin = require('mineflayer-tool').plugin
const { Vec3 } = require('vec3')
const { INBOX, makeLogger, sleep, withTimeout, plain } = require('./util')

const { GoalNear, GoalBlock, GoalXZ, GoalY, GoalFollow, GoalInvert } = goals

const HOSTILE = new Set(['zombie', 'husk', 'drowned', 'skeleton', 'stray', 'spider', 'cave_spider', 'creeper',
  'witch', 'slime', 'zombie_villager', 'pillager', 'silverfish', 'phantom', 'bogged'])
const ANIMALS = new Set(['cow', 'pig', 'sheep', 'chicken', 'rabbit', 'mooshroom'])
const BAD_FOOD = new Set(['rotten_flesh', 'spider_eye', 'poisonous_potato', 'pufferfish', 'chorus_fruit', 'suspicious_stew'])
const JUNK = new Set(['dirt', 'gravel', 'granite', 'diorite', 'andesite', 'tuff', 'calcite', 'sand', 'red_sand', 'flint',
  'netherrack', 'wheat_seeds', 'poppy', 'dandelion', 'short_grass', 'dripstone_block', 'pointed_dripstone', 'clay_ball',
  'moss_block', 'rooted_dirt', 'mud', 'sandstone', 'smooth_basalt', 'amethyst_shard', 'glow_lichen', 'bone',
  'arrow', 'string', 'gunpowder', 'kelp', 'sugar_cane', 'cactus', 'snowball', 'ice', 'oak_sapling', 'birch_sapling',
  'spruce_sapling', 'jungle_sapling', 'acacia_sapling', 'dark_oak_sapling', 'cherry_sapling', 'mangrove_propagule',
  'stick_extra', 'copper_ore', 'raw_copper', 'deepslate_copper_ore', 'lapis_lazuli', 'redstone', 'feather', 'leather',
  'white_wool', 'egg', 'apple_extra', 'beetroot_seeds', 'pumpkin_seeds', 'melon_seeds', 'torchflower_seeds'])
// Kept up to this many; the rest is thrown away when the inventory fills up.
const KEEP = { cobblestone: 64, cobbled_deepslate: 32, rotten_flesh: 8, blackstone: 16 }
// Also junk: blocks a bot digs through in bulk.
const JUNK_RE = /terracotta$|_tulip$|_sapling$|^(oxeye_daisy|cornflower|allium|azure_bluet|blue_orchid|lily_of_the_valley)$/
const PICKS = ['wooden_pickaxe', 'stone_pickaxe', 'iron_pickaxe', 'diamond_pickaxe']
const IRON_ORES = ['iron_ore', 'deepslate_iron_ore']
const COAL_ORES = ['coal_ore', 'deepslate_coal_ore']
const DIAMOND_ORES = ['diamond_ore', 'deepslate_diamond_ore']
const STONE_BLOCKS = ['stone', 'cobblestone', 'deepslate', 'cobbled_deepslate']
const STONE_ITEMS = ['cobblestone', 'cobbled_deepslate', 'blackstone']
const DIRS = [[1, 0], [0, 1], [-1, 0], [0, -1]]

class Player {
  constructor (name, opts, team) {
    this.name = name
    this.opts = opts
    this.team = team
    this.log = makeLogger(name)
    this.deaths = 0
    this.reached = { iron: null, ironPick: null, diamond: null, diamonds: 0 }
    this.phaseName = 'join'
    this.phaseSince = Date.now()
    this.diamondSince = null
    this.blacklist = new Set()
    this.heading = Math.floor(Math.random() * 4)
    this.needsRtp = true
    this.rtpDone = false
    this.paused = false
    this.stopping = false
    this.waiters = []
    this.lastPos = null
    this.lastMoveAt = Date.now()
    this.stuck = false
    this.stillOk = false // set while the bot is meant to stand still (rtp warmup, smelting, trading)
    this.lastInv = ''
    this.connected = false
    this.inboxFile = path.join(INBOX, name + '.txt')
    if (!fs.existsSync(this.inboxFile)) fs.writeFileSync(this.inboxFile, '')
    this.inboxDone = fs.statSync(this.inboxFile).size
    const all = path.join(INBOX, 'all.txt')
    if (!fs.existsSync(all)) fs.writeFileSync(all, '')
    this.allDone = fs.statSync(all).size
  }

  // ---------------------------------------------------------------- connection

  start () {
    this.log(`connecting to ${this.opts.host}:${this.opts.port} as ${this.name} (version ${this.opts.version})`)
    const bot = mineflayer.createBot({
      host: this.opts.host,
      port: this.opts.port,
      username: this.name,
      auth: 'offline',
      version: this.opts.version,
      checkTimeoutInterval: 60000
    })
    this.bot = bot
    bot.loadPlugin(pathfinder)
    bot.loadPlugin(toolPlugin)
    bot.loadPlugin(collectBlock)
    let first = true
    bot.on('spawn', () => {
      if (first) {
        first = false
        this.connected = true
        this.log(`spawned at ${this.posText()}`)
        this.setupMovements()
        this.timers()
        this.run().catch(e => this.log('brain stopped: ' + (e.stack || e.message)))
      } else {
        this.log(`respawned at ${this.posText()} (deaths so far: ${this.deaths})`)
        if (this.goBack) this.wantBack = true
        else this.needsRtp = true
        this.blacklist.clear()
      }
    })
    bot.on('death', () => {
      if (first || this.phaseName === 'join') {
        // Mineflayer reports a death from the health packet that comes before the first spawn.
        this.log('death event before the first spawn (not counted)')
        return
      }
      this.deaths++
      this.log(`DIED (#${this.deaths}) at ${this.posText()} during phase ${this.phaseName}`)
      // The server may empty the inventory before the death event, so use the last look at it.
      this.goBack = (this.valuables || 0) > 0 && !this.backTried
      this.interrupt('died')
    })
    bot.on('messagestr', (msg, position) => this.onMessage(msg, position))
    bot.on('kicked', reason => this.log('kicked: ' + JSON.stringify(reason)))
    bot.on('error', err => this.log('error: ' + err.message))
    bot.on('end', reason => {
      this.connected = false
      this.log('disconnected: ' + reason)
      this.clearTimers()
      if (!this.stopping) {
        this.log('joining again in 20 seconds')
        setTimeout(() => this.start(), 20000)
      }
    })
    bot.on('windowOpen', win => {
      if (!this.expectWindow) this.log(`a menu opened: "${this.windowTitle(win)}" with ${this.windowItems(win).length} items`)
    })
  }

  setupMovements () {
    const bot = this.bot
    const m = new Movements(bot)
    m.allowParkour = false
    m.allowSprinting = true
    m.maxDropDown = 3
    m.canOpenDoors = false
    m.liquidCost = 4 // rather walk around water
    // Keep away from lava: no breaking or stepping next to it.
    const lava = bot.registry.blocksByName.lava.id
    const nearLava = block => {
      if (!block || !block.position) return 0
      for (const [dx, dy, dz] of [[1, 0, 0], [-1, 0, 0], [0, 1, 0], [0, -1, 0], [0, 0, 1], [0, 0, -1]]) {
        const b = bot.blockAt(block.position.offset(dx, dy, dz))
        if (b && b.type === lava) return 100
      }
      return 0
    }
    m.exclusionAreasStep.push(nearLava)
    m.exclusionAreasBreak.push(nearLava)
    this.movements = m
    bot.pathfinder.setMovements(m)
    bot.pathfinder.thinkTimeout = 10000
    bot.collectBlock.movements = m
    // Save the iron pickaxe: plain stone is mined with the stone pickaxe when the bot has one.
    if (!bot.tool._origEquip) {
      bot.tool._origEquip = bot.tool.equipForBlock.bind(bot.tool)
      bot.tool.equipForBlock = async (block, options = {}) => {
        if (block && block.material === 'mineable/pickaxe' && !/ore$/.test(block.name)) {
          const cheap = this.find('stone_pickaxe')
          if (cheap && block.canHarvest(cheap.type)) {
            if (!bot.heldItem || bot.heldItem.slot !== cheap.slot) await bot.equip(cheap, 'hand')
            return
          }
        }
        return bot.tool._origEquip(block, options)
      }
      // The pathfinder digs its tunnels with its own tool choice; same rule there.
      const origBest = bot.pathfinder.bestHarvestTool
      bot.pathfinder.bestHarvestTool = block => {
        if (block && block.material === 'mineable/pickaxe' && !/ore$/.test(block.name)) {
          const cheap = this.find('stone_pickaxe')
          if (cheap && block.canHarvest(cheap.type)) return cheap
        }
        return origBest(block)
      }
    }
  }

  timers () {
    this.clearTimers()
    this.intervals = [
      setInterval(() => this.guard().catch(() => {}), 500),
      setInterval(() => this.readOrders(), 2000),
      setInterval(() => this.watchdog(), 5000),
      setInterval(() => this.logInventory(), 120000)
    ]
  }

  clearTimers () {
    for (const t of this.intervals || []) clearInterval(t)
    this.intervals = []
  }

  stop () {
    this.stopping = true
    this.clearTimers()
    try { this.bot.quit('bye') } catch (e) { /* ignore */ }
  }

  // ---------------------------------------------------------------- chat

  onMessage (msg, position) {
    const text = plain(msg).trim()
    if (!text) return
    if (position === 'game_info') return // the balance line above the hotbar
    this.log('got: ' + text)
    for (const w of [...this.waiters]) {
      if (w.re.test(text)) {
        this.waiters.splice(this.waiters.indexOf(w), 1)
        clearTimeout(w.timer)
        w.resolve(text)
      }
    }
  }

  /** Resolves with the first chat line that matches re, or null after ms. */
  waitFor (re, ms = 8000) {
    return new Promise(resolve => {
      const w = { re, resolve }
      w.timer = setTimeout(() => {
        const i = this.waiters.indexOf(w)
        if (i >= 0) this.waiters.splice(i, 1)
        resolve(null)
      }, ms)
      this.waiters.push(w)
    })
  }

  /** Sends a chat line or command, then waits for an answer that matches re (if given). */
  async cmd (text, re, ms = 8000) {
    const answer = re ? this.waitFor(re, ms) : null
    this.log('cmd: ' + text)
    this.bot.chat(text)
    if (!re) return null
    const got = await answer
    if (!got) this.log(`no answer to "${text}" within ${Math.round(ms / 1000)}s`)
    return got
  }

  // ---------------------------------------------------------------- orders

  readOrders () {
    for (const [file, key] of [[this.inboxFile, 'inboxDone'], [path.join(INBOX, 'all.txt'), 'allDone']]) {
      let size
      try { size = fs.statSync(file).size } catch (e) { continue }
      if (size < this[key]) this[key] = 0
      if (size === this[key]) continue
      const fd = fs.openSync(file, 'r')
      const buf = Buffer.alloc(size - this[key])
      fs.readSync(fd, buf, 0, buf.length, this[key])
      fs.closeSync(fd)
      const text = buf.toString('utf8')
      const lastNl = text.lastIndexOf('\n')
      if (lastNl < 0) continue
      this[key] += Buffer.byteLength(text.slice(0, lastNl + 1), 'utf8')
      for (const line of text.slice(0, lastNl).split(/\r?\n/)) {
        if (line.trim()) this.obey(line.trim()).catch(e => this.log(`order "${line}" failed: ${e.message}`))
      }
    }
  }

  async obey (order) {
    this.log('order: ' + order)
    const words = order.split(/\s+/)
    if (order.startsWith('/')) return this.cmd(order)
    switch (words[0]) {
      case 'say': return this.cmd(order.slice(4))
      case 'status': return this.log('status: ' + JSON.stringify(this.status()))
      case 'pause': this.paused = true; this.interrupt('paused'); return
      case 'resume': this.paused = false; return
      case 'rtp': this.needsRtp = true; this.interrupt('rtp order'); return
      case 'trade': return this.team.requestTrade(this.name)
      case 'toss': return this.bot.toss(this.itemId(words[1]), null, Number(words[2] || 1))
      case 'quit': return this.stop()
      default: this.log('did not understand the order: ' + order)
    }
  }

  // ---------------------------------------------------------------- helpers

  posText () {
    const p = this.bot && this.bot.entity && this.bot.entity.position
    return p ? `${Math.floor(p.x)} ${Math.floor(p.y)} ${Math.floor(p.z)}` : '?'
  }

  itemId (name) {
    const it = this.bot.registry.itemsByName[name]
    if (!it) throw new Error('unknown item ' + name)
    return it.id
  }

  blockIds (names) {
    return names.map(n => this.bot.registry.blocksByName[n]).filter(Boolean).map(b => b.id)
  }

  count (name) {
    const it = this.bot.registry.itemsByName[name]
    return it ? this.bot.inventory.count(it.id, null) : 0
  }

  countWhere (fn) {
    return this.bot.inventory.items().filter(i => fn(i.name)).reduce((a, i) => a + i.count, 0)
  }

  countLogs () { return this.countWhere(n => /_log$|_stem$/.test(n)) }
  countPlanks () { return this.countWhere(n => /_planks$/.test(n)) }
  countStone () { return this.countWhere(n => STONE_ITEMS.includes(n)) }
  find (name) { return this.bot.inventory.items().find(i => i.name === name) }

  pickTier () {
    for (let i = PICKS.length - 1; i >= 0; i--) if (this.count(PICKS[i]) > 0) return i + 1
    return 0
  }

  status () {
    const inv = {}
    for (const i of this.bot.inventory.items()) inv[i.name] = (inv[i.name] || 0) + i.count
    return {
      name: this.name,
      online: this.connected,
      pos: this.posText(),
      phase: this.phaseName,
      health: this.bot.health,
      food: this.bot.food,
      deaths: this.deaths,
      reached: this.reached,
      inventory: inv
    }
  }

  logInventory () {
    if (!this.connected) return
    const s = this.status()
    const inv = Object.entries(s.inventory).map(([k, v]) => `${k} ${v}`).join(', ')
    if (inv !== this.lastInv) this.log(`inventory at ${s.pos} (${s.phase}): ${inv || 'empty'}`)
    this.lastInv = inv
  }

  setPhase (name) {
    if (this.phaseName !== name) {
      this.log(`PHASE ${this.phaseName} -> ${name}`)
      this.phaseName = name
      this.phaseSince = Date.now()
    }
  }

  tickReached () {
    const iron = this.count('raw_iron') + this.count('iron_ingot')
    if (iron > 0 && !this.reached.iron) {
      this.reached.iron = new Date().toISOString()
      this.log(`REACHED iron (${iron}) at ${this.posText()}`)
    }
    if (this.count('iron_pickaxe') > 0 && !this.reached.ironPick) {
      this.reached.ironPick = new Date().toISOString()
      this.log('REACHED iron pickaxe')
    }
    const d = this.count('diamond')
    if (d > this.reached.diamonds) {
      if (!this.reached.diamond) this.reached.diamond = new Date().toISOString()
      this.log(`REACHED diamonds: ${d} at ${this.posText()}`)
      this.reached.diamonds = d
    }
  }

  /** Stops whatever the bot is doing (pathing, collecting, digging). The running step then fails. */
  interrupt (why) {
    this.abort = why
    const bot = this.bot
    try { bot.pathfinder.setGoal(null) } catch (e) { /* ignore */ }
    try { bot.collectBlock.cancelTask().catch(() => {}) } catch (e) { /* ignore */ }
    try { bot.stopDigging() } catch (e) { /* ignore */ }
    try { bot.clearControlStates() } catch (e) { /* ignore */ }
  }

  checkAbort () {
    if (!this.connected) throw new Error('interrupted: offline')
    if (this.abort) { const a = this.abort; this.abort = null; throw new Error('interrupted: ' + a) }
    if (this.team.holdFor(this)) throw new Error('interrupted: trading')
    if (this.paused) throw new Error('interrupted: paused')
  }

  async waitUntil (fn, ms, step = 500) {
    const end = Date.now() + ms
    while (Date.now() < end) {
      if (fn()) return true
      await sleep(step)
    }
    return fn()
  }

  async goto (goal, ms = 60000, what = 'goto') {
    const bot = this.bot
    await withTimeout(bot.pathfinder.goto(goal), ms, what, () => bot.pathfinder.setGoal(null))
  }

  // ---------------------------------------------------------------- background guards

  /** Every half second: hit hostile mobs that come close. */
  async guard () {
    const bot = this.bot
    if (!this.connected || !bot.entity) return
    const me = bot.entity.position
    // Out of air: swim up.
    if (typeof bot.oxygenLevel === 'number' && bot.oxygenLevel < 12 && bot.entity.isInWater) {
      if (!this.swimmingUp) {
        this.log(`out of air (${bot.oxygenLevel}); swimming up`)
        this.swimmingUp = true
        this.interrupt('out of air') // the pathfinder would hold the bot down
      }
      bot.setControlState('jump', true)
      bot.setControlState('forward', true)
    } else if (this.swimmingUp) {
      this.swimmingUp = false
      bot.setControlState('jump', false)
      bot.setControlState('forward', false)
      this.turn()
      this.blacklist.clear()
    }
    // Creepers: run, do not fight.
    const creeper = bot.nearestEntity(e => e.name === 'creeper' && e.position.distanceTo(me) < 7)
    const hurtBy = bot.health < 7 && bot.nearestEntity(e => e.name && HOSTILE.has(e.name) && e.position.distanceTo(me) < 6)
    const danger = creeper || hurtBy
    if (danger && !this.fleeing && !this.creeper && !this.team.holdFor(this)) {
      this.creeper = danger
      this.log(`a ${danger.name} is ${danger.position.distanceTo(me).toFixed(1)} blocks away (health ${Math.round(bot.health)}); running`)
      this.interrupt('danger')
      return
    }
    const mob = bot.nearestEntity(e => e.name && HOSTILE.has(e.name) && e.name !== 'creeper' && e.position.distanceTo(me) < 3.5)
    if (!mob) return
    if (Date.now() - (this.lastHit || 0) < 650) return
    this.lastHit = Date.now()
    try {
      const sword = bot.inventory.items().find(i => /_sword$/.test(i.name))
      if (sword && !bot.targetDigBlock && (!bot.heldItem || !/_sword$/.test(bot.heldItem.name))) await bot.equip(sword, 'hand')
      await bot.lookAt(mob.position.offset(0, (mob.height || 1.6) * 0.8, 0), true)
      bot.attack(mob)
      if (!this.fighting || this.fighting !== mob.id) {
        this.fighting = mob.id
        this.log(`fighting a ${mob.name} at ${this.posText()} (health ${Math.round(bot.health)})`)
      }
    } catch (e) { /* ignore */ }
  }

  /** Every 5 seconds: notices when the bot has not moved for a long time while it should. */
  watchdog () {
    if (!this.connected || !this.bot.entity) return
    if (this.bot.health > 0) this.valuables = this.count('diamond') + this.count('iron_pickaxe') + this.count('iron_ingot') + this.count('raw_iron')
    const p = this.bot.entity.position
    if (!this.lastPos || p.distanceTo(this.lastPos) > 1.5) {
      this.lastPos = p.clone()
      this.lastMoveAt = Date.now()
      return
    }
    const idle = this.paused || this.stillOk || this.team.holdFor(this) || this.needsRtp
    if (idle) { this.lastMoveAt = Date.now(); return }
    if (Date.now() - this.lastMoveAt > 90000) {
      this.log(`STUCK: no movement for 90s at ${this.posText()} (phase ${this.phaseName}); breaking out`)
      this.lastMoveAt = Date.now()
      this.stuck = true
      this.interrupt('stuck')
    }
  }

  async flee () {
    const creeper = this.creeper
    this.creeper = null
    if (!creeper || !creeper.isValid) return
    this.fleeing = true
    try {
      this.bot.pathfinder.setGoal(new GoalInvert(new GoalFollow(creeper, 12)), true)
      await this.waitUntil(() => !creeper.isValid || creeper.position.distanceTo(this.bot.entity.position) > 11, 8000, 250)
    } finally {
      this.bot.pathfinder.setGoal(null)
      this.fleeing = false
    }
    this.log(`ran from the ${creeper.name}, now at ${this.posText()}`)
  }

  async unstuck () {
    this.stuck = false
    const bot = this.bot
    const base = bot.entity.position.floored()
    // Dig the blocks around head and feet height that are safe to dig, then jump and walk away.
    for (const [dx, dz] of DIRS) {
      for (const dy of [0, 1]) {
        const b = bot.blockAt(base.offset(dx, dy, dz))
        if (b && b.boundingBox === 'block' && bot.canDigBlock(b) && this.movements.safeToBreak(b)) {
          try {
            await bot.tool.equipForBlock(b, {})
            await withTimeout(bot.dig(b), 8000, 'dig out', () => bot.stopDigging())
          } catch (e) { /* ignore */ }
        }
      }
    }
    bot.setControlState('jump', true)
    await sleep(600)
    bot.setControlState('jump', false)
    this.heading = (this.heading + 1 + Math.floor(Math.random() * 3)) % 4
    const t = base.offset((Math.random() - 0.5) * 12, 0, (Math.random() - 0.5) * 12)
    try { await this.goto(new GoalNear(t.x, t.y, t.z, 2), 20000, 'unstuck walk') } catch (e) { /* ignore */ }
    this.blacklist.clear()
    this.log(`unstuck attempt done, now at ${this.posText()}`)
  }

  // ---------------------------------------------------------------- the plan

  async run () {
    await sleep(2000)
    while (!this.stopping) {
      try {
        if (!this.connected) { await sleep(2000); continue }
        this.tickReached()
        if (this.paused || this.team.holdFor(this)) { this.idle = true; this.abort = null; await sleep(1000); continue }
        this.idle = false
        this.abort = null
        if (this.swimmingUp) { await sleep(500); continue }
        if (this.creeper) await this.flee()
        if (this.stuck) await this.unstuck()
        if (this.wantBack) { await this.backForItems(); continue }
        if (this.needsRtp) { await this.doRtp(); continue }
        await this.survive()
        await this.tidyInventory()
        await this.step()
      } catch (e) {
        if (!/interrupted/.test(e.message)) this.log('step failed: ' + e.message)
        await sleep(1500)
      }
    }
  }

  /** Pickaxes wear out: keep a stone one for plain stone, and remake the iron one from spare ingots. */
  async spareTools () {
    const tier = this.pickTier()
    if (tier >= 3 && !this.count('stone_pickaxe') && this.countStone() >= 3 && this.countLogs() * 4 + this.countPlanks() + this.count('stick') * 2 >= 4) {
      this.log('my stone pickaxe wore out; making a new one')
      await this.ensureSticks(2)
      const table = await this.ensureTable()
      await this.craft('stone_pickaxe', 1, table)
      await this.pickUp(table)
    }
  }

  async step () {
    await this.spareTools()
    const tier = this.pickTier()
    if (tier === 0) { this.setPhase('wood'); return this.woodPhase() }
    if (tier === 1) { this.setPhase('stone'); return this.stonePhase() }
    if (tier === 2) { this.setPhase('iron'); return this.ironPhase() }
    this.setPhase('diamond')
    return this.diamondPhase()
  }

  readyToTrade () {
    if (this.pickTier() < 3) return false
    if (this.count('diamond') > 0) return true
    return this.diamondSince && Date.now() - this.diamondSince > this.opts.diamondMinutes * 60000
  }

  // ---------------------------------------------------------------- rtp

  async doRtp () {
    this.setPhase('rtp')
    const bot = this.bot
    this.stillOk = true
    try {
      await sleep(3000)
      for (let attempt = 1; attempt <= 5; attempt++) {
        if (!this.connected) return
        const start = bot.entity.position.clone()
        let menu = null
        const onWin = win => { menu = win }
        bot.once('windowOpen', onWin)
        const reply = await this.cmd(attempt === 1 || !this.rtpMenuSeen ? '/rtp' : '/rtp default',
          /random|wait|safe location|failed|Unknown|permission|Teleporting in|Searching/i, 10000)
        bot.removeListener('windowOpen', onWin)
        if (menu) {
          this.rtpMenuSeen = true
          this.log(`/rtp opened a menu "${this.windowTitle(menu)}": ${this.windowItems(menu).map(i => i.name).join(', ')}; closing it and using /rtp default`)
          bot.closeWindow(menu)
          continue
        }
        if (reply && /Unknown|permission/i.test(reply)) {
          this.log('this bot may not use /rtp: ' + reply)
          break
        }
        const wait = reply && reply.match(/wait (\d+)/i)
        if (wait) {
          this.log(`rtp cooldown, waiting ${wait[1]}s`)
          await sleep((Number(wait[1]) + 2) * 1000)
          continue
        }
        const moved = await this.waitUntil(() => bot.entity.position.distanceTo(start) > 30, 30000)
        if (moved) {
          this.log(`RTP done: from ${Math.floor(start.x)} ${Math.floor(start.y)} ${Math.floor(start.z)} to ${this.posText()}`)
          this.rtpDone = true
          this.blacklist.clear()
          this.heading = Math.floor(Math.random() * 4)
          await sleep(4000) // let the chunks arrive
          return
        }
        this.log(`rtp attempt ${attempt} did not move me (answer: ${reply || 'none'})`)
        await sleep(5000)
      }
      this.log('giving up on /rtp, playing from here')
    } finally {
      this.needsRtp = false
      this.stillOk = false
    }
  }

  /** After a death with good items: /back to the death place and pick the items up. */
  async backForItems () {
    this.wantBack = false
    this.goBack = false
    this.backTried = true
    setTimeout(() => { this.backTried = false }, 10 * 60000)
    this.setPhase('back')
    const bot = this.bot
    await sleep(2000)
    const start = bot.entity.position.clone()
    this.stillOk = true
    let reply
    try {
      for (let attempt = 1; attempt <= 4; attempt++) {
        const failed = this.waitFor(/Failed to teleport back|cannot teleport|wait \d+/i, 6000)
        reply = await this.cmd('/back', /Teleport|back|wait|cooldown|no |Unknown|permission/i, 8000)
        const moved = this.waitUntil(() => bot.entity.position.distanceTo(start) > 30, 15000)
        const why = await Promise.race([failed, moved.then(() => null)])
        if (bot.entity.position.distanceTo(start) > 30 || (await moved)) break
        const wait = why && why.match(/wait (\d+)/i)
        this.log(`/back refused (${why || reply}); trying again`)
        await sleep(((wait ? Number(wait[1]) : 3) + 2) * 1000)
      }
    } finally {
      this.stillOk = false
    }
    if (bot.entity.position.distanceTo(start) <= 30) {
      this.log(`/back did not take me to my death place (${reply}); using /rtp`)
      this.needsRtp = true
      return
    }
    this.log(`/back took me to ${this.posText()}; picking up my things`)
    const before = bot.inventory.items().length
    const end = Date.now() + 40000
    while (Date.now() < end) {
      const drop = bot.nearestEntity(e => e.name === 'item' && e.position.distanceTo(bot.entity.position) < 16)
      if (!drop) break
      try { await this.goto(new GoalNear(drop.position.x, drop.position.y, drop.position.z, 0), 12000, 'pick up') } catch (e) { if (this.creeper) break }
      await sleep(300)
    }
    this.log(`picked up my things: ${before} -> ${bot.inventory.items().length} stacks; diamonds ${this.count('diamond')}, iron pickaxe ${this.count('iron_pickaxe')}`)
  }

  // ---------------------------------------------------------------- survival

  async survive () {
    const bot = this.bot
    const hasFood = bot.inventory.items().some(i => bot.registry.foodsByName[i.name] && !BAD_FOOD.has(i.name))
    if (!hasFood && bot.food < 18 && Date.now() - (this.lastHunt || 0) > 60000) {
      const me = bot.entity.position
      if (bot.nearestEntity(e => e.name && ANIMALS.has(e.name) && e.position.distanceTo(me) < 16)) {
        this.lastHunt = Date.now()
        await this.hunt()
      }
    }
    if (bot.food <= 14 || (bot.health < 16 && bot.food < 20)) {
      const ok = await this.eat()
      if (!ok && bot.food <= 8) await this.hunt()
    }
  }

  async eat () {
    const bot = this.bot
    const foods = bot.registry.foodsByName
    let items = bot.inventory.items().filter(i => foods[i.name] && !BAD_FOOD.has(i.name))
    if (!items.length && bot.food <= 6) items = bot.inventory.items().filter(i => i.name === 'rotten_flesh')
    if (!items.length) return false
    items.sort((a, b) => (foods[b.name] ? foods[b.name].foodPoints : 0) - (foods[a.name] ? foods[a.name].foodPoints : 0))
    const food = items[0]
    try {
      await bot.equip(food, 'hand')
      await withTimeout(bot.consume(), 6000, 'eat')
      this.log(`ate ${food.name}, food now ${bot.food}`)
      return true
    } catch (e) {
      this.log(`eating ${food.name} failed: ${e.message}`)
      return false
    }
  }

  async hunt () {
    const bot = this.bot
    const me = bot.entity.position
    const prey = bot.nearestEntity(e => e.name && ANIMALS.has(e.name) && e.position.distanceTo(me) < 48)
    if (!prey) {
      this.log(`hungry (food ${bot.food}) and no animals near; looking around`)
      await this.exploreStep(30)
      return
    }
    this.log(`hunting a ${prey.name} (food ${bot.food})`)
    const sword = bot.inventory.items().find(i => /_sword$/.test(i.name)) || bot.inventory.items().find(i => /_axe$/.test(i.name))
    if (sword) await bot.equip(sword, 'hand').catch(() => {})
    bot.pathfinder.setGoal(new GoalFollow(prey, 1), true)
    const end = Date.now() + 30000
    try {
      while (prey.isValid && Date.now() < end) {
        this.checkAbort()
        if (prey.position.distanceTo(bot.entity.position) < 3.2) {
          await bot.lookAt(prey.position.offset(0, prey.height / 2, 0), true)
          bot.attack(prey)
        }
        await sleep(600)
      }
    } finally {
      bot.pathfinder.setGoal(null)
    }
    await sleep(800)
    await this.pickupNearby(8)
  }

  async pickupNearby (radius = 6) {
    const bot = this.bot
    for (let i = 0; i < 6; i++) {
      const drop = bot.nearestEntity(e => e.name === 'item' && e.position.distanceTo(bot.entity.position) < radius)
      if (!drop) return
      try { await this.goto(new GoalNear(drop.position.x, drop.position.y, drop.position.z, 0), 10000, 'pick up') } catch (e) { return }
      await sleep(400)
    }
  }

  async tidyInventory () {
    const bot = this.bot
    if (bot.inventory.emptySlotCount() > 4) return
    const seen = {}
    for (const item of bot.inventory.items()) {
      const keep = KEEP[item.name]
      if (JUNK.has(item.name) || JUNK_RE.test(item.name)) {
        await bot.tossStack(item).catch(() => {})
        continue
      }
      if (keep !== undefined) {
        seen[item.name] = (seen[item.name] || 0) + item.count
        if (seen[item.name] > keep) await bot.tossStack(item).catch(() => {})
      }
    }
    this.log(`threw away junk, ${bot.inventory.emptySlotCount()} free slots`)
  }

  // ---------------------------------------------------------------- moving and mining

  findTarget (names, radius) {
    const bot = this.bot
    const ids = this.blockIds(names)
    const spots = bot.findBlocks({ matching: ids, maxDistance: radius, count: 40 })
    for (const p of spots) {
      if (this.blacklist.has(p.toString())) continue
      const b = bot.blockAt(p)
      if (b) return b
    }
    return null
  }

  async collect (block, ms = 60000) {
    const bot = this.bot
    const key = block.position.toString()
    const name = block.name
    try {
      await withTimeout(bot.collectBlock.collect(block, { ignoreNoPath: true }), ms, 'collect ' + name, () => {
        bot.collectBlock.cancelTask().catch(() => {})
        bot.pathfinder.setGoal(null)
      })
    } catch (e) {
      this.blacklist.add(key)
      if (/interrupted|died/.test(e.message) || this.abort) throw e
      this.log(`could not get ${name} at ${key}: ${e.message}`)
      return false
    }
    const now = bot.blockAt(block.position)
    if (now && now.type === block.type) { this.blacklist.add(key); return false }
    return true
  }

  /**
   * Mines blocks of the given names until want() is true or maxMs is over. When none is in reach it
   * explores (on the surface), digs a staircase down (above targetY) or tunnels (at targetY).
   */
  async mineUntil (names, want, opts = {}) {
    const end = Date.now() + (opts.maxMs || 240000)
    let failures = 0
    while (!want() && Date.now() < end) {
      this.checkAbort()
      this.tickReached()
      await this.survive()
      await this.tidyInventory()
      const extra = opts.extra ? opts.extra() : []
      const block = this.findTarget(names.concat(extra), opts.radius || 32)
      if (block) {
        const ok = await this.collect(block)
        if (ok) { failures = 0; if (opts.onGot) opts.onGot(block) } else if (++failures > 6) { failures = 0; await this.moveOn(opts) }
        continue
      }
      await this.moveOn(opts)
    }
    return want()
  }

  async moveOn (opts) {
    const y = Math.floor(this.bot.entity.position.y)
    if (opts.targetY === undefined) return this.exploreStep(opts.exploreDist || 40)
    if (y > opts.targetY + 2) return this.descendStep(opts.targetY)
    return this.tunnelStep(opts.targetY)
  }

  turn () { this.heading = (this.heading + (Math.random() < 0.5 ? 1 : 3)) % 4 }

  async exploreStep (dist = 40) {
    const p = this.bot.entity.position
    const [dx, dz] = DIRS[this.heading]
    const tx = Math.floor(p.x + dx * dist + (Math.random() - 0.5) * 16)
    const tz = Math.floor(p.z + dz * dist + (Math.random() - 0.5) * 16)
    try {
      await this.goto(new GoalXZ(tx, tz), 60000, 'explore')
    } catch (e) {
      if (/interrupted/.test(e.message) || this.abort) throw e
      this.turn()
    }
  }

  async descendStep (targetY) {
    const p = this.bot.entity.position.floored()
    const [dx, dz] = DIRS[this.heading]
    const drop = Math.min(6, p.y - targetY)
    const t = p.offset(dx * drop, -drop, dz * drop)
    this.descendFails = this.descendFails || 0
    try {
      if (this.descendFails >= 4) {
        await this.goto(new GoalY(p.y - 3), 45000, 'dig down')
      } else {
        await this.goto(new GoalBlock(t.x, t.y, t.z), 60000, 'staircase down')
      }
      this.descendFails = 0
    } catch (e) {
      if (/interrupted/.test(e.message) || this.abort) throw e
      this.descendFails++
      this.turn()
      if (this.descendFails > 8) this.descendFails = 0
    }
  }

  async tunnelStep (targetY) {
    const p = this.bot.entity.position.floored()
    const [dx, dz] = DIRS[this.heading]
    const t = p.offset(dx * 10, 0, dz * 10)
    try {
      await this.goto(new GoalBlock(t.x, targetY, t.z), 75000, 'tunnel')
    } catch (e) {
      if (/interrupted/.test(e.message) || this.abort) throw e
      this.turn()
    }
  }

  // ---------------------------------------------------------------- crafting

  async craft (name, times = 1, table = null) {
    const bot = this.bot
    let recipes = bot.recipesFor(this.itemId(name), null, 1, table)
    for (let i = 0; i < 3 && !recipes.length; i++) {
      // Right after another craft the inventory can lag behind; look again.
      await sleep(400)
      recipes = bot.recipesFor(this.itemId(name), null, 1, table)
    }
    if (!recipes.length) throw new Error(`cannot craft ${name}: missing materials`)
    const before = this.count(name)
    this.expectWindow = true
    try {
      await bot.craft(recipes[0], times, table)
    } finally {
      this.expectWindow = false
    }
    // The inventory update can come a moment after craft() returns.
    await this.waitUntil(() => this.count(name) > before, 3000, 100)
    await sleep(600) // the used ingredients can show up a moment later still
    this.log(`crafted ${name}${times > 1 ? ' x' + times : ''} (now ${this.count(name)})`)
  }

  async ensurePlanks (n) {
    while (this.countPlanks() < n) {
      const log = this.bot.inventory.items().find(i => /_log$|_stem$/.test(i.name))
      if (!log) return false
      const planks = log.name.replace(/^stripped_/, '').replace(/_log$|_stem$/, '_planks')
      await this.craft(planks, 1, null)
    }
    return true
  }

  /** At least n planks of one kind (made from one kind of log); returns that planks name or null. */
  async ensureSamePlanks (n) {
    const inv = this.bot.inventory.items()
    const kinds = {}
    for (const i of inv) {
      if (/_planks$/.test(i.name)) kinds[i.name] = (kinds[i.name] || 0) + i.count
      if (/_log$|_stem$/.test(i.name)) {
        const k = i.name.replace(/^stripped_/, '').replace(/_log$|_stem$/, '_planks')
        kinds[k] = (kinds[k] || 0) + i.count * 4
      }
    }
    const best = Object.entries(kinds).sort((a, b) => b[1] - a[1])[0]
    if (!best || best[1] < n) return null
    const kind = best[0]
    try {
      while (this.count(kind) < n) await this.craft(kind, 1, null)
    } catch (e) {
      this.log(`could not get ${n} ${kind}: ${e.message}`)
      return null
    }
    return kind
  }

  async ensureSticks (n) {
    while (this.count('stick') < n) {
      if (!(await this.ensurePlanks(2))) return false
      await this.craft('stick', 1, null)
    }
    return true
  }

  /** A crafting table within reach: one nearby, the one in the inventory, or a new one. */
  async ensureTable () {
    const bot = this.bot
    const near = bot.findBlock({ matching: this.blockIds(['crafting_table']), maxDistance: 4 })
    if (near) return near
    if (!this.count('crafting_table')) {
      if (!(await this.ensurePlanks(4))) throw new Error('no wood for a crafting table')
      await this.craft('crafting_table', 1, null)
    }
    return this.placeNear('crafting_table')
  }

  /** Breaks a placed block again and picks it up, so the bot carries its table and furnace along. */
  async pickUp (block) {
    if (!block) return
    const now = this.bot.blockAt(block.position)
    if (!now || now.name !== block.name) return
    await this.collect(now, 20000)
  }

  /** Places an item from the inventory on the ground right next to the bot and returns the block. */
  async placeNear (name, headroom = false) {
    const bot = this.bot
    const item = this.find(name)
    if (!item) throw new Error('no ' + name + ' to place')
    const base = bot.entity.position.floored()
    const spots = [[1, 0], [-1, 0], [0, 1], [0, -1], [1, 1], [-1, -1], [1, -1], [-1, 1], [2, 0], [0, 2], [-2, 0], [0, -2]]
    const errors = []
    const free = b => b && (b.boundingBox === 'empty') && !/water|lava/.test(b.name)
    for (let pass = 0; pass < 2; pass++) {
      for (const [dx, dz] of spots) {
        const target = base.offset(dx, 0, dz)
        let b = bot.blockAt(target)
        const below = bot.blockAt(target.offset(0, -1, 0))
        if (!below || below.boundingBox !== 'block') continue
        if (headroom && !free(bot.blockAt(target.offset(0, 1, 0)))) continue // a chest needs air above to open
        if (!free(b)) {
          // Second pass: make room in a tunnel wall.
          if (pass === 0 || !b || !bot.canDigBlock(b) || !this.movements.safeToBreak(b) || /ore$/.test(b.name)) continue
          try {
            await bot.tool.equipForBlock(b, {})
            await withTimeout(bot.dig(b), 8000, 'make room', () => bot.stopDigging())
          } catch (e) { continue }
          b = bot.blockAt(target)
          if (!free(b)) continue
        }
        try {
          await bot.equip(this.find(name), 'hand')
          await bot.lookAt(target.offset(0.5, 0.5, 0.5), true)
          await bot.placeBlock(below, new Vec3(0, 1, 0))
          const placed = bot.blockAt(target)
          if (placed && (placed.name === name || placed.boundingBox !== 'empty')) {
            this.log(`placed ${name} at ${target} (${placed.name})`)
            return placed
          }
        } catch (e) {
          errors.push(e.message)
          await sleep(150)
        }
      }
    }
    if (errors.length) this.log(`placing ${name} failed ${errors.length} times, last: ${errors[errors.length - 1]}`)
    // Somewhere else next time.
    await this.exploreStep(8).catch(() => {})
    throw new Error('found no place for ' + name)
  }

  // ---------------------------------------------------------------- phases

  async woodPhase () {
    const wantLogs = 10
    const wood = () => this.countLogs() * 4 + this.countPlanks()
    if (wood() < 16) {
      await this.mineUntil(this.logBlockNames(), () => this.countLogs() >= wantLogs, { maxMs: 240000, radius: 48, exploreDist: 50 })
      if (wood() < 16) return // keep looking next round
    }
    await this.ensurePlanks(9)
    await this.ensureSticks(2)
    const table = await this.ensureTable()
    await this.craft('wooden_pickaxe', 1, table)
    await this.pickUp(table)
  }

  logBlockNames () {
    return Object.keys(this.bot.registry.blocksByName).filter(n => /_log$/.test(n) && !/^stripped_/.test(n))
  }

  async stonePhase () {
    const want = 24
    if (this.countStone() < want) {
      if (this.countLogs() * 4 + this.countPlanks() < 6) {
        await this.mineUntil(this.logBlockNames(), () => this.countLogs() >= 3, { maxMs: 180000, radius: 48 })
      }
      const y = Math.floor(this.bot.entity.position.y)
      await this.mineUntil(STONE_BLOCKS, () => this.countStone() >= want, { maxMs: 240000, radius: 24, targetY: y - 10 })
      if (this.countStone() < 4) return
    }
    await this.ensureSticks(3)
    const table = await this.ensureTable()
    await this.craft('stone_pickaxe', 1, table)
    if (!this.bot.inventory.items().some(i => /_sword$/.test(i.name)) && this.countStone() >= 2) {
      await this.ensureSticks(1)
      await this.craft('stone_sword', 1, table).catch(e => this.log(e.message))
    }
    if (!this.count('furnace') && this.countStone() >= 8) await this.craft('furnace', 1, table).catch(e => this.log(e.message))
    await this.pickUp(table)
  }

  async ironPhase () {
    const iron = () => this.count('raw_iron') + this.count('iron_ingot')
    if (this.count('iron_ingot') >= 3) {
      await this.ensureSticks(2)
      const table = await this.ensureTable()
      await this.craft('iron_pickaxe', 1, table)
      await this.pickUp(table)
      return
    }
    const longEnough = Date.now() - this.phaseSince > 15 * 60000
    if (iron() >= 6 || (iron() >= 3 && longEnough)) {
      await this.smelt('raw_iron', this.count('raw_iron'))
      return
    }
    await this.mineUntil(IRON_ORES, () => iron() >= 6, {
      maxMs: 240000,
      radius: 32,
      targetY: 16,
      extra: () => (this.count('coal') < 8 ? COAL_ORES : [])
    })
  }

  async diamondPhase () {
    if (!this.diamondSince) {
      this.diamondSince = Date.now()
      this.log('starting the diamond hunt: going down to y -54')
    }
    // Keep a spare iron supply and coal if seen, but diamonds come first.
    const have = this.count('diamond')
    await this.mineUntil(DIAMOND_ORES, () => this.count('diamond') > have, {
      maxMs: 300000,
      radius: 16,
      targetY: -54,
      extra: () => (this.count('raw_iron') + this.count('iron_ingot') < 4 ? IRON_ORES : [])
    })
  }

  // ---------------------------------------------------------------- smelting

  async smelt (input, n) {
    if (n <= 0) return
    const bot = this.bot
    this.setPhase('smelting')
    let furnace = bot.findBlock({ matching: this.blockIds(['furnace']), maxDistance: 4 })
    if (!furnace) {
      if (!this.count('furnace')) {
        if (this.countStone() < 8) {
          const y = Math.floor(bot.entity.position.y)
          await this.mineUntil(STONE_BLOCKS, () => this.countStone() >= 8, { maxMs: 180000, radius: 16, targetY: y - 4 })
        }
        const table = await this.ensureTable()
        await this.craft('furnace', 1, table)
        await this.pickUp(table)
      }
      furnace = await this.placeNear('furnace')
    }
    // Fuel: coal does 8 items, planks 1.5, logs 1.5.
    let fuel = null
    let fuelCount = 0
    if (this.count('coal') > 0) { fuel = 'coal'; fuelCount = Math.min(this.count('coal'), Math.ceil(n / 8)) } else {
      await this.ensurePlanks(Math.ceil(n / 1.5))
      const planks = bot.inventory.items().find(i => /_planks$/.test(i.name))
      if (planks) { fuel = planks.name; fuelCount = Math.min(planks.count, Math.ceil(n / 1.5)) }
    }
    if (!fuel) throw new Error('nothing to burn in the furnace')
    this.stillOk = true
    this.expectWindow = true
    let win
    try {
      win = await withTimeout(bot.openFurnace(furnace), 10000, 'open furnace')
      await win.putFuel(this.itemId(fuel), null, fuelCount)
      await win.putInput(this.itemId(input), null, n)
      this.log(`smelting ${n} ${input} with ${fuelCount} ${fuel}`)
      const end = Date.now() + n * 10500 + 15000
      while (Date.now() < end) {
        const out = win.outputItem()
        if (out && out.count >= n) break
        if (!win.inputItem() && out) break
        await sleep(1000)
      }
      if (win.outputItem()) await win.takeOutput()
      if (win.inputItem()) await win.takeInput().catch(() => {})
    } finally {
      this.expectWindow = false
      this.stillOk = false
      if (win) win.close()
    }
    await sleep(500)
    this.log(`smelted: now ${this.count('iron_ingot')} iron ingots`)
    await this.pickUp(furnace)
  }

  // ---------------------------------------------------------------- menus and trading helpers

  windowTitle (win) {
    // The title comes as JSON text or as NBT; the first "text" or "translate" value is enough.
    const js = typeof win.title === 'string' ? win.title : JSON.stringify(win.title)
    const m = js.match(/"(?:text|translate)":(?:\{"type":"string","value":)?"([^"]+)"/)
    return plain(m ? m[1] : js)
  }

  windowItems (win) {
    const n = win.inventoryStart || win.slots.length
    return win.slots.slice(0, n).filter(Boolean)
  }

  loreText (item) {
    try { return plain(JSON.stringify(item.customLore || '')) } catch (e) { return '' }
  }

  /** Runs a command that opens a menu and waits for the menu. */
  async openMenu (command, ms = 8000) {
    const bot = this.bot
    this.expectWindow = true
    try {
      const opened = new Promise(resolve => bot.once('windowOpen', resolve))
      this.cmd(command)
      return await withTimeout(opened, ms, 'menu from ' + command)
    } finally {
      this.expectWindow = false
    }
  }

  /** Clicks a slot of the open menu and waits for the next menu to open. */
  async clickForMenu (slot, ms = 8000) {
    const bot = this.bot
    this.expectWindow = true
    try {
      const opened = new Promise(resolve => bot.once('windowOpen', resolve))
      await bot.clickWindow(slot, 0, 0)
      return await withTimeout(opened, ms, 'menu after click ' + slot)
    } finally {
      this.expectWindow = false
    }
  }

  closeMenu () {
    const bot = this.bot
    if (bot.currentWindow) bot.closeWindow(bot.currentWindow)
  }

  async walkTo (pos, range = 2, ms = 30000) {
    await this.goto(new GoalNear(pos.x, pos.y, pos.z, range), ms, 'walk')
  }

  /** Throws count items toward the position of another player. */
  async tossToward (pos, name, count) {
    const bot = this.bot
    await bot.lookAt(pos.offset(0, 1.0, 0), true)
    await bot.toss(this.itemId(name), null, count)
    this.log(`threw ${count} ${name} toward ${Math.floor(pos.x)} ${Math.floor(pos.y)} ${Math.floor(pos.z)}`)
  }
}

module.exports = { Player, STONE_ITEMS }
