'use strict'
// Small checks of the parts that need no server: node --test (from testing/minebots).
const test = require('node:test')
const assert = require('node:assert')
const { plain, withTimeout, sleep } = require('../lib/util')
const { Player } = require('../lib/player')
const { Team } = require('../lib/team')

test('plain strips colour codes', () => {
  assert.strictEqual(plain('§aPaid §f$8.00§a to §fTestSeller'), 'Paid $8.00 to TestSeller')
})

test('withTimeout gives the result in time and stops the work after the time', async () => {
  assert.strictEqual(await withTimeout(Promise.resolve(5), 1000, 'quick'), 5)
  let stopped = false
  await assert.rejects(withTimeout(sleep(500), 50, 'slow', () => { stopped = true }), /timeout after/)
  assert.ok(stopped)
})

test('windowTitle reads JSON text and NBT titles', () => {
  const p = Object.create(Player.prototype)
  assert.strictEqual(p.windowTitle({ title: '{"text":"Buy Item"}' }), 'Buy Item')
  assert.strictEqual(p.windowTitle({ title: { type: 'compound', value: { text: { type: 'string', value: 'Auction House' } } } }), 'Auction House')
  assert.strictEqual(p.windowTitle({ title: '{"translate":"container.crafting"}' }), 'container.crafting')
})

test('the chat waiter takes the first matching line, and gives null after the time', async () => {
  const p = Object.create(Player.prototype)
  p.waiters = []
  p.log = () => {}
  const paid = p.waitFor(/Paid \$/, 1000)
  p.onMessage('[NE] Balance: $1.00', 'system')
  p.onMessage('§a[NE] Paid $8.00 to TestSeller.', 'system')
  assert.strictEqual(await paid, '[NE] Paid $8.00 to TestSeller.')
  assert.strictEqual(await p.waitFor(/never/, 30), null)
})

test('the balance line above the hotbar is not logged or matched', async () => {
  const p = Object.create(Player.prototype)
  p.waiters = []
  const lines = []
  p.log = t => lines.push(t)
  const w = p.waitFor(/Balance/, 50)
  p.onMessage('-$1.00 payment · Balance $5.00', 'game_info')
  assert.strictEqual(await w, null)
  assert.deepStrictEqual(lines, [])
})

test('roles: names with buyer and seller win, else first and last', () => {
  const team = new Team({ tradeAfter: 75 })
  const fake = name => ({ name, connected: true, bot: { entity: {} } })
  for (const n of ['Alpha', 'TestSeller', 'TestBuyer']) team.add(fake(n))
  assert.strictEqual(team.role('seller', -1).name, 'TestSeller')
  assert.strictEqual(team.role('buyer', 0).name, 'TestBuyer')
  const plainTeam = new Team({ tradeAfter: 75 })
  for (const n of ['A', 'B', 'C']) plainTeam.add(fake(n))
  assert.strictEqual(plainTeam.role('seller', -1).name, 'C')
  assert.strictEqual(plainTeam.role('buyer', 0).name, 'A')
})
