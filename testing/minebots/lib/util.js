'use strict'
// Small helpers shared by the bots: logging to a file per bot, sleeping, timeouts.
const fs = require('fs')
const path = require('path')

const HERE = path.join(__dirname, '..')
const LOGS = path.join(HERE, 'logs')
const INBOX = path.join(HERE, 'inbox')
fs.mkdirSync(LOGS, { recursive: true })
fs.mkdirSync(INBOX, { recursive: true })

function stamp () {
  const d = new Date()
  const p = n => String(n).padStart(2, '0')
  return `${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

/** A logger that writes "HH:MM:SS text" to logs/<name>.log and to the console. */
function makeLogger (name) {
  const file = path.join(LOGS, name + '.log')
  return function log (text) {
    const line = `${stamp()} ${text}`
    console.log(`${name}: ${text}`)
    try { fs.appendFileSync(file, line + '\n', 'utf8') } catch (e) { console.error('log write failed', e.message) }
  }
}

const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))

/**
 * Waits for a promise, but at most ms milliseconds. On timeout it calls onTimeout (to stop the
 * work, for example the pathfinder) and throws an Error whose message starts with "timeout".
 */
async function withTimeout (promise, ms, what, onTimeout) {
  let timer
  const timeout = new Promise((resolve, reject) => {
    timer = setTimeout(() => {
      try { if (onTimeout) onTimeout() } catch (e) { /* ignore */ }
      reject(new Error(`timeout after ${Math.round(ms / 1000)}s: ${what}`))
    }, ms)
  })
  try {
    return await Promise.race([promise, timeout])
  } finally {
    clearTimeout(timer)
  }
}

/** Strips Minecraft colour codes. */
function plain (text) {
  return String(text).replace(/§[0-9a-fk-or]/gi, '')
}

module.exports = { HERE, LOGS, INBOX, makeLogger, sleep, withTimeout, plain, stamp }
