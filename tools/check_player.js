// Runs the script of the app's player page against a pretend YouTube, with commands and answers arriving in every order,
// and makes sure that what plays in the end is what should: node tools/check_player.js <VideoStage.kt> [seed]
const fs = require('fs')
const src = fs.readFileSync(process.argv[2], 'utf8')
const page = src.slice(src.indexOf('internal fun playerPage('))
const script = page.slice(page.indexOf('<script>') + 8, page.indexOf('</script>'))
let seed = +process.argv[3] || 1
const rnd = () => { seed = (seed + 0x6D2B79F5) | 0; let t = Math.imul(seed ^ (seed >>> 15), 1 | seed); t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t; return ((t ^ (t >>> 14)) >>> 0) / 4294967296 }
const pick = a => a[Math.floor(rnd() * a.length)]

function world(first, quiet, again, wait) {
  let time = 0, jobs = [], heard = []
  const after = (ms, f) => { const j = { at: time + ms, f, n: jobs.length }; jobs.push(j); return j }
  const run = until => { for (;;) { jobs.sort((a, b) => a.at - b.at); if (!jobs.length || jobs[0].at > until) break; const j = jobs.shift(); time = Math.max(time, j.at); if (!j.off) j.f() } time = Math.max(time, until) }
  const yt = { state: -1, video: first, playing: false, mute: false, job: null, violations: [] }
  const YT = { Player: function (id, o) {
    yt.video = o.videoId; yt.mute = !!o.playerVars.mute
    const cancel = () => { if (yt.job) yt.job.off = true; yt.job = null }
    const say = n => { yt.state = n; yt.playing = n === 1; o.events.onStateChange({ data: n }) }
    const go = () => { cancel(); yt.job = after(20 + rnd() * 900, () => { say(3); yt.job = after(20 + rnd() * 400, () => say(1)) }) }
    // The frame hears of a command a moment after it was given.
    const later = f => after(5, f)
    this.getVideoData = () => ({ video_id: yt.video })
    this.getPlayerState = () => yt.state
    this.loadVideoById = v => later(() => { yt.video = v; say(-1); go() })
    this.cueVideoById = v => later(() => { cancel(); yt.video = v; say(5) })
    this.playVideo = () => later(() => { if (yt.state !== 1) go() })
    this.pauseVideo = () => later(() => { cancel(); if (yt.state === 1 || yt.state === 3) say(2) })
    this.stopVideo = () => later(() => { cancel(); say(5) })
    this.seekTo = () => {}
    this.mute = () => { yt.mute = true }; this.unMute = () => { yt.mute = false }
    after(100 + rnd() * 1500, () => { o.events.onReady(); if (o.playerVars.autoplay && yt.state === -1) go() })
  } }
  const window = { skylark: { postMessage: s => heard.push(s) } }
  const body = script.replaceAll('$videoId', first).replaceAll('$quiet', quiet).replaceAll('$again', again).replaceAll('$wait', wait).replaceAll('$APP_ORIGIN', 'x')
  const api = new Function('window', 'YT', 'skylark', 'location', body + ';return { cue, go, show, quiet, rest, leave, back, want: () => want, away: () => away, ready: onYouTubeIframeAPIReady }')(window, YT, window.skylark, {})
  after(rnd() * 1200, api.ready)
  return { api, yt, run, heard, now: () => time, end: () => { yt.state = 0; yt.playing = false } }
}

let runs = 0, bad = 0
for (let n = 0; n < 60000 && bad < 5; n++) {
  const wait0 = rnd() < .5, w = world('first', false, rnd() < .5, wait0)
  // What the app thinks should be so.
  let should = { id: 'first', play: !wait0, quiet: false }, away = false, log = [wait0 ? 'made to wait' : 'made to play']
  const steps = Math.floor(rnd() * 9)
  for (let i = 0; i < steps; i++) {
    w.run(w.now() + pick([0, 0, 10, 300, 2500]))
    const op = pick(['cue', 'go', 'show', 'rest', 'leave', 'back', 'quiet'])
    const id = pick(['first', 'b', 'c'])
    if (op === 'cue') { w.api.cue(id, true); should = { id, play: false, quiet: false } }
    else if (op === 'go') { if (!should.id || should.play) continue; const q = rnd() < .5; w.api.go(q); should.play = true; should.quiet = q }
    else if (op === 'show') { const q = rnd() < .5; w.api.show(id, q, false); should = { id, play: true, quiet: q } }
    else if (op === 'rest') { w.api.rest(); should = { id: null, play: false } }
    else if (op === 'leave') { if (away) continue; w.api.leave(); away = true }
    else if (op === 'back') { if (!away) continue; w.api.back(); away = false }
    else { if (!should.play) continue; const q = rnd() < .5; w.api.quiet(q); should.quiet = q }
    log.push(op + (['cue', 'show'].includes(op) ? ' ' + id : '') + ' @' + Math.round(w.now()))
  }
  w.run(w.now() + 9000)
  const wrong = []
  if (w.yt.playing !== (should.play && !away)) wrong.push(w.yt.playing ? 'plays when it should not' : 'does not play')
  if (should.play && w.yt.video !== should.id) wrong.push('plays ' + w.yt.video + ', not ' + should.id)
  if (should.play && w.yt.mute !== should.quiet) wrong.push('sound is ' + (w.yt.mute ? 'off' : 'on'))
  if (!should.play && should.id && w.yt.video !== should.id) wrong.push('waits with ' + w.yt.video + ', not ' + should.id)
  if (away) { w.api.back(); w.run(w.now() + 9000); if (w.yt.playing !== should.play) wrong.push('on return ' + (w.yt.playing ? 'plays when it should not' : 'does not play')) }
  runs++
  if (wrong.length) { bad++; console.log('WRONG', wrong.join('; '), '\n   ', log.join(' | ')) }
}
console.log(runs, 'runs,', bad, 'wrong')
process.exit(bad ? 1 : 0)
