'use strict'
// Starts real-player bots (Mineflayer) that play survival on the test server and trade with each
// other using NeoEssentials money. See README.md.
//
//   node bot.js [NAME ...] [--host localhost] [--port 25667] [--version 1.21.1]
//               [--trade-after 75] [--diamond-minutes 30]
const fs = require('fs')
const path = require('path')
const { Player } = require('./lib/player')
const { Team } = require('./lib/team')
const { LOGS, sleep } = require('./lib/util')

function parseArgs (argv) {
  const opts = { host: 'localhost', port: 25667, version: '1.21.1', tradeAfter: 75, diamondMinutes: 30, names: [] }
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i]
    const next = () => argv[++i]
    if (a === '--host') opts.host = next()
    else if (a === '--port') opts.port = Number(next())
    else if (a === '--version') opts.version = next()
    else if (a === '--trade-after') opts.tradeAfter = Number(next())
    else if (a === '--diamond-minutes') opts.diamondMinutes = Number(next())
    else if (a === '--help' || a === '-h') { console.log(fs.readFileSync(path.join(__dirname, 'README.md'), 'utf8')); process.exit(0) }
    else opts.names.push(a)
  }
  if (!opts.names.length) opts.names = ['TestBuyer', 'TestFriend', 'TestSeller']
  return opts
}

async function main () {
  const opts = parseArgs(process.argv.slice(2))
  const team = new Team(opts)
  team.log(`starting ${opts.names.join(', ')} on ${opts.host}:${opts.port}, trade after ${opts.tradeAfter} min, diamond hunt ${opts.diamondMinutes} min`)
  for (const name of opts.names) {
    const p = new Player(name, opts, team)
    team.add(p)
    p.start()
    await sleep(6000) // one at a time, the server also has to make their accounts
  }
  setInterval(() => {
    // "quit" in inbox/all.txt stops every bot; then the program ends.
    if (team.players.every(p => p.stopping)) { team.log('all bots quit'); setTimeout(() => process.exit(0), 2000); return }
    team.tick()
  }, 10000)
  // A status file for whoever watches: position, phase, inventory and what each bot reached.
  setInterval(() => {
    const s = team.players.map(p => { try { return p.status() } catch (e) { return { name: p.name, online: false } } })
    fs.writeFileSync(path.join(LOGS, 'status.json'), JSON.stringify({ at: new Date().toISOString(), trades: team.results, bots: s }, null, 2))
  }, 15000)
  const stop = () => {
    team.log('stopping the bots')
    for (const p of team.players) p.stop()
    setTimeout(() => process.exit(0), 1500)
  }
  process.on('SIGINT', stop)
  process.on('SIGTERM', stop)
}

process.on('unhandledRejection', e => console.error('unhandled:', e && (e.stack || e.message || e)))
main()
