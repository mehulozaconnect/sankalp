// Dayline reminder service: rings your phone, watch and laptop on time even when Dayline is asleep.
// Every minute it looks at the reminders each signed-in device listed (pushq/{uid}), checks the task is still open,
// claims the reminder (same claim the app uses, so nothing rings twice) and sends a Web Push to every device.
const { onSchedule } = require('firebase-functions/v2/scheduler');
const { onRequest } = require('firebase-functions/v2/https');
const admin = require('firebase-admin');
const webpush = require('web-push');

admin.initializeApp();
const db = admin.firestore();
const REGION = 'asia-south1';
const ekey = k => encodeURIComponent(k).replace(/\./g, '%2E');
const FN = `https://${REGION}-${process.env.GCLOUD_PROJECT || JSON.parse(process.env.FIREBASE_CONFIG || '{}').projectId}.cloudfunctions.net/act`;
const WINDOW = 20 * 60e3; // a reminder older than this is not sent any more

async function vapid() {
  const ref = db.doc('admin/vapid'); const s = await ref.get();
  if (s.exists) return s.data();
  const k = webpush.generateVAPIDKeys(); const v = { publicKey: k.publicKey, privateKey: k.privateKey };
  await ref.set(v); await db.doc('pub/vapid').set({ publicKey: k.publicKey });
  return v;
}

// A checklist alert is only sent while at least one of its items is still open
async function ckOpen(uid, it) {
  try { const s = await db.doc(`users/${uid}/items/${ekey('chk:' + it.ck)}`).get(); if (!s.exists) return true; const v = s.data(); if (v.x || !v.d) return true; const c = JSON.parse(v.d); if ((it.ids || []).includes('@ret')) return !!c.rt; return Array.isArray(c.items) && c.items.some(x => !x.d && (it.ids || []).includes(x.id)); } catch (e) { return true; }
}
async function taskOf(uid, id) {
  const s = await db.doc(`users/${uid}/items/${ekey('task:' + id)}`).get();
  if (!s.exists) return null; const v = s.data(); if (v.x || !v.d) return null;
  try { const t = JSON.parse(v.d); t.__u = v.u || 0; return t; } catch (e) { return null; }
}

// Is a calendar meeting (or a pause) on right now? Read fresh, so a meeting added while Dayline was closed counts too. Returns when it ends, or 0
async function busyEnd(uid, q, now) {
  let end = q.pause && q.pause.a <= now && q.pause.b > now ? q.pause.b : 0; if (q.mq === false || q.mq === undefined) return end;
  try { const s = await db.doc(`users/${uid}/items/${ekey('pcal:all')}`).get(); const v = s.exists ? s.data() : null; if (!v || v.x || !v.d) return end;
    const W = (JSON.parse(v.d).ev || []).filter(e => !e[4] && e[7] !== 2 && !/holiday|birthday|contacts/i.test(e[5] || '') && e[3] > e[2] && e[3] - e[2] <= 6 * 3600e3).map(e => [e[2] - 6e4, e[3]]).sort((a, b) => a[0] - b[0]);
    W.forEach(([a, b]) => { if ((a <= now || (end && a <= end + 5 * 6e4)) && b > now && b > end) end = b; });
  } catch (e) { } return end;
}

async function claim(uid, ck) {
  const ref = db.doc(`users/${uid}/items/${ekey('claim:' + ck)}`);
  try {
    return await db.runTransaction(async tx => {
      const d = await tx.get(ref);
      if (d.exists && Date.now() - (d.data().u || 0) < 6 * 3600e3) return false;
      tx.set(ref, { d: '1', u: Date.now(), x: false, k: 'claim', by: 'server' }); return true;
    });
  } catch (e) { return false; }
}

async function sendAll(uid, subs, payload) {
  let n = 0;
  await Promise.all(subs.map(async s => {
    const body = JSON.stringify({ ...payload, data: { ...(payload.data || {}), u: uid, dev: s.id, tok: s.tok } });
    try { await webpush.sendNotification(s.sub, body, { TTL: 900, urgency: 'high', topic: (payload.close ? 'c' + payload.id : (payload.tag || 'd')).replace(/[^A-Za-z0-9_-]/g, '').slice(0, 32) || 'd' }); n++; }
    catch (e) { if (e.statusCode === 404 || e.statusCode === 410) await db.doc(`pushq/${uid}/subs/${s.id}`).delete().catch(() => { }); else console.warn('push', uid, s.id, e.statusCode, e.body); }
  }));
  return n;
}

// What the server should still do after a Done / Snooze tapped while the app was asleep
// (only taps newer than the task's last change count: once the app has applied them, the task itself says what to do)
function actState(acts, it, tu) {
  const mine = (acts || []).filter(a => a.id === it.id && (a.sub || null) === (it.sub || null) && a.at > (tu || 0) - 5000);
  if (mine.some(a => a.type === 'done')) return 'drop';
  const z = mine.filter(a => a.type === 'snooze').sort((a, b) => b.until - a.until)[0];
  if (z && !it.z && it.at < z.until + 6 * 3600e3) return 'drop';
  if (it.z && it.aat && tu > it.aat + 5000) return 'drop';
  return 'ok';
}

// The minute timer: each run books the next one a minute later (Cloud Tasks). The scheduler job and any app that
// finds the service quiet can restart the chain; named tasks make sure only one chain ever runs.
const PROJECT = process.env.GCLOUD_PROJECT || JSON.parse(process.env.FIREBASE_CONFIG || '{}').projectId;
const TICK_URL = `https://${REGION}-${PROJECT}.cloudfunctions.net/tick`;
let tasksClient = null;
async function chain() {
  try {
    const { CloudTasksClient } = require('@google-cloud/tasks'); tasksClient = tasksClient || new CloudTasksClient();
    const num = '776337315217'; // project number: the default compute account runs the timer
    const parent = tasksClient.queuePath(PROJECT, REGION, 'dayline');
    const next = (Math.floor(Date.now() / 60e3) + 1) * 60e3;
    await tasksClient.createTask({ parent, task: { name: `${parent}/tasks/tick-${next / 60e3}`, scheduleTime: { seconds: next / 1000 }, dispatchDeadline: { seconds: 60 },
      httpRequest: { httpMethod: 'POST', url: TICK_URL, headers: { 'Content-Type': 'application/json' }, body: Buffer.from('{}').toString('base64'), oidcToken: { serviceAccountEmail: `${num}-compute@developer.gserviceaccount.com`, audience: TICK_URL } } } });
  } catch (e) { if (e.code !== 6) console.warn('chain', e.code, e.message); }
}

exports.tick = onSchedule({ schedule: 'every 1 minutes', region: REGION, timeZone: 'Asia/Kolkata', retryCount: 0, memory: '256MiB', timeoutSeconds: 50 }, async () => {
  await chain();
  await runTick();
});

async function runTick() {
  const v = await vapid();
  webpush.setVapidDetails('mailto:dayline@example.invalid', v.publicKey, v.privateKey);
  const now = Date.now();
  await db.doc('pub/beat').set({ t: now });
  try { await hisaabTick(now); } catch (e) { console.warn('hisaab', e.message); } // kept apart: never holds up Dayline's reminders
  const users = await db.collection('pushq').get();
  for (const u of users.docs) {
    const uid = u.id, q = u.data() || {};
    const stRef = db.doc(`pushs/${uid}`); const st = (await stRef.get()).data() || {};
    const sent = st.sent || {}; let acts = (st.acts || []).filter(a => now - a.at < 24 * 3600e3);
    // Snoozes tapped on the watch / lock screen while the app was asleep: ring again at the chosen time
    const extra = [];
    acts.filter(a => a.type === 'snooze').forEach(a => extra.push({ k: (a.sub ? 's' + a.sub : 't' + a.id) + '|z' + a.until, at: a.until, id: a.id, sub: a.sub || null, title: a.title || 'Reminder', body: a.sub ? 'Snoozed. ' + (a.ptitle ? 'Part of ' + a.ptitle : '') : 'Snoozed reminder', tag: a.tag || ('t' + a.id), z: 1, aat: a.at }));
    // Water nudge (works while the app sleeps; buttons log straight from the lock screen or watch)
    if (q.water && q.water.on) {
      const ws = { ...(st.ws || {}) }; const wx = (st.wx || []).filter(e => now - e.t < 36 * 3600e3);
      const nd = waterDecide(q.water, ws, wx, now);
      if (nd && !(await claim(uid, 'water|' + ws.day + '|' + Math.floor(now / 30e3)))) { /* another tick already sent this one */ } else if (nd) { const wsubs = (await db.collection(`pushq/${uid}/subs`).get()).docs.map(d => ({ id: d.id, ...d.data() })).filter(x => x.sub && x.sub.endpoint);
        await sendAll(uid, wsubs, { title: nd.title, body: nd.body, tag: 'water', actions: waterActions(+q.water.cup || 250), data: { water: 1, fn: FN }, pop: false }); }
      if (JSON.stringify(ws) !== JSON.stringify(st.ws || {})) await stRef.set({ ws }, { merge: true });
    }
    const held = (st.held || []).filter(h => now - h.at < WINDOW && !sent[h.k]), hk = new Set(held.map(h => h.k));
    let items = [...(q.items || []).filter(it => it && !hk.has(it.k)), ...extra.filter(it => !hk.has(it.k)), ...held].filter(it => it && it.k && it.at <= now + 15e3 && now - it.at < WINDOW && !sent[it.k]);
    if (!items.length) { if (Object.keys(sent).length > 300 || acts.length !== (st.acts || []).length) await stRef.set({ sent: prune(sent, now), acts }, { merge: true }); continue; }
    { const end = await busyEnd(uid, q, now), go1 = items.filter(it => it.med); if (end && go1.length) items = go1; else if (end) { const add = items.map(it => ({ ...it, at: end + 6e4 })), ks = new Set(add.map(x => x.k)); await stRef.set({ acts, held: [...held.filter(h => !ks.has(h.k)), ...add].slice(-60) }, { merge: true }); continue; } }
    // The Dayline phone app (full-screen card) already rings the phone and watch: then send only to the laptop
    const allSubs = (await db.collection(`pushq/${uid}/subs`).get()).docs.map(d => ({ id: d.id, ...d.data() })).filter(s => s.sub && s.sub.endpoint);
    const subs = allSubs.filter(s => !(q.native && s.phone));
    for (const it of items) {
      if (sent[it.k]) continue; sent[it.k] = now;
      if (it.hold) { // everything that waited for the meeting to end: only what is still open
        const L = []; for (const x of it.hold) { if (sent[x.k]) continue; if (x.id) { const t = await taskOf(uid, x.id); if (!t || t.done || (x.dl && t.dl !== x.dl)) continue; if (x.sub) { const c = (t.subs || []).find(z => z.id === x.sub); if (!c || c.d) continue; } } sent[x.k] = now; L.push(x); }
        const to = L.some(x => x.ck || x.dl) ? allSubs : subs; if (!L.length || !to.length || !(await claim(uid, it.k))) continue;
        await sendAll(uid, to, { title: L.length === 1 ? L[0].title : `${L.length} reminders waited for you`, body: L.length === 1 ? 'Waited until you were free' : L.slice(0, 4).map(x => x.title).join(' · ') + (L.length > 4 ? ` +${L.length - 4} more` : ''), tag: 'hold', actions: it.actions || [], data: { reflect: 1, url: './#today', fn: FN }, pop: false });
        continue;
      }
      if (it.ping) { // Reflect: evening check-in, morning intention, Sunday story, letters (no task behind it)
        if (it.med) { const me = allSubs.filter(s => s.id === it.dev); if (me.length && await claim(uid, it.k)) await sendAll(uid, me, { title: it.title, body: it.body, tag: 'med', actions: [], data: { reflect: 1, url: it.url, fn: FN }, pop: true }); continue; } // meditation timer: only the device it runs on
        if (it.dl) { const t = await taskOf(uid, it.id); if (!t || t.done || t.dl !== it.dl) continue; } // deadline moved or task done
        const to = it.ck || it.dl ? allSubs : subs; // checklists: the Dayline phone app does not ring these, so the phone gets them here too
        if (!to.length || (it.ck && !(await ckOpen(uid, it))) || !(await claim(uid, it.k))) continue;
        await sendAll(uid, to, { title: it.title, body: it.body, tag: it.tag || 'reflect', actions: Array.isArray(it.actions) ? it.actions : [], data: { reflect: 1, url: it.url || './#reflect', fn: FN }, pop: false });
        continue;
      }
      const t = await taskOf(uid, it.id);
      if (!t || t.done) continue;
      if (actState(acts, it, t.__u) === 'drop') continue;
      if (it.sub) { const c = (t.subs || []).find(x => x.id === it.sub); if (!c || c.d) continue; }
      if (!subs.length) continue;
      if (!(await claim(uid, it.k))) continue;
      await sendAll(uid, subs, { title: it.title, body: it.body, tag: it.tag, data: { id: it.id, sub: it.sub || undefined, k: it.k, title: it.title, ptitle: it.ptitle || '', fn: FN }, pop: q.pop !== false, card: q.card !== false });
    }
    await stRef.set({ sent: prune(sent, now), acts, held: held.filter(h => !sent[h.k]) }, { merge: true });
  }
}

// ---------- Hisaab: at your reminder times, a nudge if nothing was logged since the last one ----------
// Hisaab keeps pushq/{uid}/hisaab/cfg = { on, times: ['13:00', ...], tz, last: time of your newest entry } and its devices in pushq/{uid}/hsubs
const hmLabel = m => { const h = Math.floor(m / 60), mm = m % 60; return (h % 12 || 12) + (mm ? ':' + String(mm).padStart(2, '0') : '') + (h < 12 ? ' am' : ' pm'); };
async function hisaabTick(now) {
  const cfgs = await db.collectionGroup('hisaab').get();
  for (const d of cfgs.docs) {
    const par = d.ref.parent.parent; if (d.id !== 'cfg' || !par || par.parent.id !== 'pushq') continue;
    const uid = par.id, c = d.data() || {}; if (c.on === false) continue;
    const tz = +c.tz || 330, L = new Date(now + tz * 6e4), day = L.toISOString().slice(0, 10), hm = L.getUTCHours() * 60 + L.getUTCMinutes();
    const times = [...new Set((Array.isArray(c.times) && c.times.length ? c.times : ['13:00', '18:45', '22:15']).map(hm2m))].filter(x => x >= 0 && x < 1440).sort((a, b) => a - b);
    const i = times.findIndex(t => hm >= t && hm < t + 20); if (i < 0) continue;
    const key = day + '|' + times[i];
    if ((c.sent || {})[key] || (+c.snz || 0) > now) continue;
    const mid = now - (hm * 60 + L.getUTCSeconds()) * 1000 - L.getUTCMilliseconds();
    const since = i > 0 ? mid + times[i - 1] * 6e4 : mid + 7 * 3600e3;
    const mine = await db.runTransaction(async tx => { const s = await tx.get(d.ref); const v = s.data() || {}; if ((v.sent || {})[key]) return false;
      const sent = {}; Object.entries(v.sent || {}).forEach(([k, t]) => { if (now - t < 3 * 864e5) sent[k] = t; }); sent[key] = now; tx.set(d.ref, { sent }, { merge: true }); return true; }).catch(() => false);
    if (!mine || (+c.last || 0) >= since) continue; // already logged something since then: no nudge
    const subs = (await db.collection(`pushq/${uid}/hsubs`).get()).docs.map(x => ({ id: x.id, ...x.data() })).filter(x => x.sub && x.sub.endpoint);
    const when = i > 0 ? hmLabel(times[i - 1]) : 'this morning';
    const body = JSON.stringify({ hisaab: 1, title: i > 0 ? `Nothing logged since ${when}` : 'Nothing logged yet today', body: 'Spent anything? Tap to add it to Hisaab.', tag: 'hisaab-log', url: './?action=add' });
    await Promise.all(subs.map(async x => { try { await webpush.sendNotification(x.sub, body, { TTL: 1800, urgency: 'high', topic: 'hisaablog' }); }
      catch (e) { if (e.statusCode === 404 || e.statusCode === 410) await db.doc(`pushq/${uid}/hsubs/${x.id}`).delete().catch(() => { }); else console.warn('hisaab push', uid, x.id, e.statusCode); } }));
  }
}

// ---------- Water: a gentle nudge only when you're behind ----------
const fmtMl = ml => ml >= 1000 ? (Math.round(ml / 100) / 10).toString().replace(/\.0$/, '') + ' L' : ml + ' ml';
const hm2m = s => { const [h, m] = String(s || '0:0').split(':').map(Number); return h * 60 + (m || 0); };
function waterTotal(W, wx, day) {
  const log = (W.log || []).map(x => Array.isArray(x) ? { t: x[0], ml: x[1] } : x).filter(x => x && x.t);
  const extra = (wx || []).filter(e => e.day === day && !log.some(x => Math.abs(x.t - e.t) < 3000 && x.ml === e.ml));
  return { tot: log.reduce((a, x) => a + (+x.ml || 0), 0) + extra.reduce((a, e) => a + e.ml, 0), last: Math.max(0, ...log.map(x => x.t), ...extra.map(e => e.t)) };
}
// Returns a nudge to send now (and updates ws), or null. Same rules as the app uses when it is open.
function waterDecide(W, ws, wx, now) {
  if (!W || !W.on) return null;
  const L = new Date(now + (W.tz || 330) * 6e4), day = L.toISOString().slice(0, 10), hm = L.getUTCHours() * 60 + L.getUTCMinutes();
  if (ws.day !== day || W.day !== day) { if (ws.day !== day) Object.assign(ws, { day, n: 0, miss: 0, ign: 0, last: 0, lastTot: 0, meals: {}, snz: 0 }); if (W.day !== day) W = { ...W, log: [] }; }
  const a = hm2m(W.from || '09:00'), b = hm2m(W.to || '21:00'); if (hm < a || hm >= b) return null;
  if (W.quiet) { const [qs, qe] = W.quiet.map(hm2m); if (qs <= qe ? (hm >= qs && hm < qe) : (hm >= qs || hm < qe)) return null; }
  const goal = +W.goal || 2500, cup = +W.cup || 250; const { tot, last } = waterTotal(W, wx, day);
  if (tot >= goal) return null;
  if ((W.focus || 0) > now) return null;
  if ((W.mtg || []).some(m => m.s <= now && now < m.e)) return null;
  if (now < Math.max(W.snz || 0, ws.snz || 0)) return null;
  if (now - last < 45 * 6e4) return null;
  if ((ws.miss || 0) >= (+W.maxN || 6)) return null; // only nudges you didn't act on count towards the daily limit
  const pace = Math.round(goal * Math.max(0, Math.min(1, (hm - a) / Math.max(1, b - a))) / 50) * 50, behind = pace - tot;
  const sinceNudge = now - (ws.last || 0);
  let kind = null;
  const mEnd = W.meet !== false && (W.mtg || []).find(m => m.e - m.s >= 30 * 6e4 && now >= m.e && now - m.e < 10 * 6e4);
  const meal = W.meals ? ['13:30', '20:30'].find(m => hm >= hm2m(m) && hm < hm2m(m) + 10 && !(ws.meals || {})[m]) : null;
  if ((mEnd || meal) && behind > 0 && sinceNudge >= 30 * 6e4) kind = mEnd ? 'meet' : 'meal';
  else if (behind >= cup && sinceNudge >= ((ws.ign || 0) >= 2 ? 180 : ws.last && tot > (ws.lastTot || 0) ? 60 : 90) * 6e4) kind = 'behind'; // you answered the last one: a little sooner
  if (!kind) return null;
  const missed = !!ws.last && tot <= (ws.lastTot || 0); ws.ign = missed ? (ws.ign || 0) + 1 : 0; if (missed) ws.miss = (ws.miss || 0) + 1;
  ws.last = now; ws.n = (ws.n || 0) + 1; ws.lastTot = tot; if (meal) (ws.meals ||= {})[meal] = 1;
  const g = Math.max(1, Math.round(behind / cup));
  const title = kind === 'meet' ? '💧 Meeting done. Have a glass' : kind === 'meal' ? '💧 A glass with your meal' : g === 1 ? '💧 1 glass behind' : '💧 Time for a glass';
  return { title, body: `${fmtMl(tot)} of ${fmtMl(goal)} · ${g >= 2 && behind >= cup ? g + ' glasses behind · tap +2' : behind >= cup ? 'one now keeps you on track' : fmtMl(goal - tot) + ' to go'}`, pct: Math.round(tot / goal * 100) };
}
const waterActions = cup => [{ action: 'w' + cup, title: '+1 glass' }, { action: 'w' + cup * 2, title: '+2' }, { action: 'wsnz', title: 'Later' }];

function prune(sent, now) { const o = {}; Object.entries(sent).forEach(([k, t]) => { if (now - t < 3 * 24 * 3600e3) o[k] = t; }); return o; }

// Done / Snooze tapped on a notification (phone lock screen or watch): note it right away, and close the same reminder on your other devices
exports.act = onRequest({ region: REGION, cors: true, memory: '256MiB' }, async (req, res) => {
  try {
    const b = typeof req.body === 'string' ? JSON.parse(req.body || '{}') : (req.body || {});
    const { u, dev, tok, type, id } = b;
    if (!u || !dev || !tok || (!['kick', 'water', 'wsnz'].includes(type) && !id) || !['done', 'snooze', 'seen', 'kick', 'close', 'water', 'wsnz'].includes(type)) { res.status(400).send('bad'); return; }
    const s = await db.doc(`pushq/${u}/subs/${String(dev).replace(/\//g, '')}`).get();
    if (!s.exists || s.data().tok !== tok) { res.status(403).send('no'); return; }
    if (type === 'kick') { // an app found the service quiet: restart the minute timer
      const b2 = await db.doc('pub/beat').get(); if (!b2.exists || Date.now() - (b2.data().t || 0) > 150e3) { await chain(); await runTick(); }
      res.status(200).send('ok'); return; }
    if (type === 'water' || type === 'wsnz') { // +1 glass or Later from the lock screen / watch
      const at = +b.at || Date.now(); const ref = db.doc(`pushs/${u}`); const st = (await ref.get()).data() || {}; const q = (await db.doc(`pushq/${u}`).get()).data() || {}; const W = q.water || {};
      const day = new Date(at + (W.tz || 330) * 6e4).toISOString().slice(0, 10);
      if (type === 'wsnz') { const ws = { ...(st.ws || {}) }; ws.snz = at + 60 * 6e4; await ref.set({ ws }, { merge: true }); res.status(200).send('ok'); return; }
      const ml = Math.max(10, Math.min(3000, Math.round(+b.ml || W.cup || 250)));
      const wx = [...(st.wx || []).filter(e => Date.now() - e.t < 36 * 3600e3), { t: at, ml, day }];
      const before = waterTotal(W.day === day ? W : { ...W, log: [] }, st.wx || [], day).tot, after = before + ml;
      await ref.set({ wx }, { merge: true });
      if (W.goal && before < W.goal && after >= W.goal) { const v = await vapid(); webpush.setVapidDetails('mailto:dayline@example.invalid', v.publicKey, v.privateKey);
        const subs = (await db.collection(`pushq/${u}/subs`).get()).docs.map(d => ({ id: d.id, ...d.data() })).filter(x => x.sub && x.sub.endpoint);
        await sendAll(u, subs, { title: '💧 Water goal reached', body: `${fmtMl(after)} today. Nicely done.`, tag: 'water', actions: [], data: { water: 1 }, pop: false }); }
      res.status(200).send('ok'); return;
    }
    const at = +b.at || Date.now(); const mins = Math.min(1440, Math.max(1, +b.mins || 10));
    const a = { type, id: String(id), sub: b.sub ? String(b.sub) : null, at, title: String(b.title || '').slice(0, 200), ptitle: String(b.ptitle || '').slice(0, 200), tag: String(b.tag || '').slice(0, 80) };
    if (type === 'snooze') a.until = at + mins * 6e4;
    // close the same reminder on your other devices (quiet message, nothing new pops up)
    if (type !== 'seen') {
      const v = await vapid(); webpush.setVapidDetails('mailto:dayline@example.invalid', v.publicKey, v.privateKey);
      const others = (await db.collection(`pushq/${u}/subs`).get()).docs.map(d => ({ id: d.id, ...d.data() })).filter(x => x.id !== dev && x.sub && x.sub.endpoint);
      await sendAll(u, others, { close: 1, id: String(id), sub: b.sub ? String(b.sub) : undefined });
    }
    if (type === 'close') { res.status(200).send('ok'); return; }
    if (type !== 'seen') await db.doc(`pushs/${u}`).set({ acts: admin.firestore.FieldValue.arrayUnion(a) }, { merge: true });
    // Done: save it to your tasks right away, so the app, the widget and your other devices show it without waiting for this phone's browser to open Dayline
    if (type === 'done') {
      try {
        const ref = db.doc(`users/${u}/items/${ekey('task:' + a.id)}`); const s0 = await ref.get();
        const v = s0.exists ? s0.data() : null; const t = v && !v.x && v.d ? JSON.parse(v.d) : null;
        if (t && a.sub) { const c = (t.subs || []).find(x => x.id === a.sub); if (c && !c.d) { c.d = true; c.nagAt = 0; c.snoozeUntil = 0; await ref.set({ d: JSON.stringify(t), u: Date.now(), x: false, k: 'task' }, { merge: true }); } }
        else if (t && t.repeat) await db.doc(`users/${u}/items/${ekey('pdone:' + at)}`).set({ d: JSON.stringify({ id: a.id, date: t.date || '', at }), u: Date.now(), x: false, k: 'pdone' });
        else if (t && !t.done) { t.done = true; t.doneAt = at; t.nagAt = 0; t.snoozeUntil = 0; await ref.set({ d: JSON.stringify(t), u: Date.now(), x: false, k: 'task' }, { merge: true }); }
      } catch (e) { console.warn('done save', e.message); }
    }
    // close it on your other devices (they pick this up through sync)
    if (b.tag) await db.doc(`users/${u}/items/${ekey('pact:' + at + '-' + Math.random().toString(36).slice(2, 7))}`).set({ d: JSON.stringify({ tag: a.tag, id: a.id, sub: a.sub }), u: Date.now(), x: false, k: 'pact' });
    res.status(200).send('ok');
  } catch (e) { console.warn(e); res.status(500).send('err'); }
});
