var S={projects:[],settings:{}};
const $ = (s, el = document) => el.querySelector(s);
const pad = n => String(n).padStart(2, '0');
const ymd = d => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
const today = () => ymd(new Date());
const WDRE = '(?:mon(?:day)?|tue(?:s|sday)?|wed(?:nesday)?|thu(?:r|rs|rsday)?|fri(?:day)?|sat(?:urday)?|sun(?:day)?)';
const MONRE = '(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sep(?:t|tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)';
const DATEPAT = '(?:day\\s+after\\s+tomorrow|today|tod|aaj|tomorrow|tmrw|tmr|tom|kal|parso|next\\s+week|next\\s+month|next\\s+year|end\\s+of\\s+(?:the\\s+)?(?:month|year)|in\\s+\\d+\\s*(?:days?|weeks?|months?)|(?:next\\s+|this\\s+)?' + WDRE + '|\\d{1,2}(?:st|nd|rd|th)?\\s+' + MONRE + '(?:\\s+\\d{4})?|' + MONRE + '\\s+(?:\\d{4}|\\\'\\d{2})(?!\\d)|' + MONRE + '\\s+\\d{1,2}(?:st|nd|rd|th)?(?:\\s+\\d{4})?|\\d{1,2}/\\d{1,2}(?:/\\d{2,4})?|\\d{1,2}-\\d{1,2}-\\d{2,4})';
const pYmd = s => { const [y, m, d] = s.split('-').map(Number); return new Date(y, m - 1, d); };
function addPlan(t) { if (!t.date || t.done) return; (S.plan[t.date] ||= []); if (!S.plan[t.date].includes(t.id)) S.plan[t.date].push(t.id); }
function setDate(t, date) { t.nagAt = 0; t.nagN = 0; t.snoozeUntil = 0; const old = t.date; if (old && date && date > old && old <= today()) t.pushed = (t.pushed || 0) + 1; t.date = date; t.firedKeys = []; if (date) t.someday = false; addPlan(t); }
const addDays = (s, n) => { const d = pYmd(s); d.setDate(d.getDate() + n); return ymd(d); };
function nextWeekday(i, allowToday, from) { const d = from ? pYmd(from) : new Date(); d.setHours(0, 0, 0, 0); let k = 0; while (!(d.getDay() === i && (allowToday || k > 0))) { d.setDate(d.getDate() + 1); k++; } return ymd(d); }
const wdIndex = w => ['sun', 'mon', 'tue', 'wed', 'thu', 'fri', 'sat'].indexOf(w.slice(0, 3).toLowerCase());
const dayDiff = (a, b) => Math.round((pYmd(b) - pYmd(a)) / 864e5);
function mkDate(d, m, y) {
  if (m < 0 || m > 11 || d < 1 || d > 31) return null;
  let yr = y ? +y : new Date().getFullYear(); if (yr < 100) yr += 2000;
  const dt = new Date(yr, m, d); if (dt.getMonth() !== m) return null;
  if (!y && ymd(dt) < today()) dt.setFullYear(yr + 1);
  return ymd(dt);
}
const monIndex = w => ['jan', 'feb', 'mar', 'apr', 'may', 'jun', 'jul', 'aug', 'sep', 'oct', 'nov', 'dec'].indexOf(w.slice(0, 3).toLowerCase());
function dateFrom(w) {
  w = w.trim().toLowerCase().replace(/\s+/g, ' '); const td = today(); let m;
  if (/^(today|tod|aaj)$/.test(w)) return td;
  if (/^(tomorrow|tmrw|tmr|tom|kal)$/.test(w)) return addDays(td, 1);
  if (/^(parso|day after tomorrow)$/.test(w)) return addDays(td, 2);
  if (w === 'next week') return nextWeekday(1, false);
  if (w === 'next month' || w === 'next year') { const n = new Date(), d = n.getDate(); const t = w === 'next month' ? new Date(n.getFullYear(), n.getMonth() + 1, 1) : new Date(n.getFullYear() + 1, n.getMonth(), 1); t.setDate(Math.min(d, new Date(t.getFullYear(), t.getMonth() + 1, 0).getDate())); return ymd(t); }
  if ((m = w.match(/^end of (?:the )?(month|year)$/))) { const d = new Date(); return ymd(m[1] === 'month' ? new Date(d.getFullYear(), d.getMonth() + 1, 0) : new Date(d.getFullYear(), 11, 31)); }
  if ((m = w.match(/^in (\d+) ?(days?|weeks?|months?)$/))) { const n = +m[1]; if (m[2][0] === 'm') { const d = new Date(); d.setMonth(d.getMonth() + n); return ymd(d); } return addDays(td, m[2][0] === 'w' ? n * 7 : n); }
  if ((m = w.match(new RegExp('^(?:(next|this) )?(' + WDRE + ')$')))) { let d = nextWeekday(wdIndex(m[2]), m[1] !== 'next'); if (m[1] === 'next' && dayDiff(td, d) < 2) d = addDays(d, 7); return d; }
  if ((m = w.match(new RegExp('^(\\d{1,2})(?:st|nd|rd|th)? (' + MONRE + ')(?: (\\d{4}))?$')))) return mkDate(+m[1], monIndex(m[2]), m[3]);
  if ((m = w.match(new RegExp("^(" + MONRE + ") (\\d{4}|'\\d{2})$")))) return mkDate(1, monIndex(m[1]), m[2].replace("'", ''));
  if ((m = w.match(new RegExp('^(' + MONRE + ') (\\d{1,2})(?:st|nd|rd|th)?(?: (\\d{4}))?$')))) return mkDate(+m[2], monIndex(m[1]), m[3]);
  if ((m = w.match(/^(\d{1,2})[/-](\d{1,2})(?:[/-](\d{2,4}))?$/))) return mkDate(+m[1], +m[2] - 1, m[3]);
  return null;
}
const getTask = id => S.tasks.find(t => t.id === id);
const plStepDay = x => { const t = x.taskId && getTask(x.taskId), at = t && t.done && t.doneAt || x.d && x.at; return at ? ymd(new Date(at)) : ''; };
function toHM(h, mi, ap, ctxEvening) {
  h = +h; mi = +(mi || 0); if (h > 23 || mi > 59) return null;
  if (ap) { ap = ap.toLowerCase(); if (h > 12 || h < 1) return null; if (h === 12) h = ap === 'pm' ? 12 : 0; else if (ap === 'pm') h += 12; }
  else if (h >= 1 && h <= 7) h += 12; else if (ctxEvening && h < 12) h += 12;
  return pad(h) + ':' + pad(mi);
}
let MT_SIG = null; function mtStamp() { const now = Date.now(), first = !MT_SIG; const nx = {}; S.tasks.forEach(t => { const { mt, firedKeys, nagAt, nagN, ...rest } = t; const j = JSON.stringify(rest); nx[t.id] = j; if (!first && MT_SIG[t.id] !== undefined && MT_SIG[t.id] !== j) t.mt = now; }); MT_SIG = nx; }
const uiConfirm = (title, msg, ok = 'Delete', danger = true) => uiDialog({ title, msg, ok, danger });
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
function uiDialog({ title, msg, ok = 'OK', danger = false, input = null, value = '', ph = '' }) {
  return new Promise(res => {
    let el = document.getElementById('dlg'); if (!el) { el = document.createElement('div'); el.id = 'dlg'; el.className = 'dlg'; document.body.appendChild(el); }
    el.innerHTML = `<div class="dlg-b" role="dialog" aria-modal="true" aria-labelledby="dlgT"><h3 id="dlgT">${esc(title || msg)}</h3>${title && msg ? `<p>${esc(msg)}</p>` : ''}${input != null ? `<input class="inp" id="dlgI" type="${input}" value="${esc(value)}" placeholder="${esc(ph)}" autocomplete="off">` : ''}<div class="dlg-a"><button type="button" class="q" id="dlgN">Cancel</button><button type="button" class="${danger ? 'dg' : ''}" id="dlgY">${esc(ok)}</button></div></div>`;
    requestAnimationFrame(() => el.classList.add('on'));
    const done = v => { el.classList.remove('on'); document.removeEventListener('keydown', key, true); setTimeout(() => { if (!el.classList.contains('on')) el.innerHTML = ''; }, 200); res(v); };
    const yes = () => done(input != null ? $('#dlgI').value : true), no = () => done(input != null ? null : false);
    const key = e => { if (e.key === 'Escape') { e.preventDefault(); e.stopPropagation(); no(); } else if (e.key === 'Enter') { e.preventDefault(); e.stopPropagation(); yes(); } };
    document.addEventListener('keydown', key, true); $('#dlgY').onclick = yes; $('#dlgN').onclick = no; el.onclick = e => { if (e.target === el) no(); };
    setTimeout(() => { const i = $('#dlgI'); if (i) { i.focus(); i.select(); } else $('#dlgY').focus(); }, 60);
  });
}
const uiPrompt = (title, value = '', ph = '', type = 'text') => uiDialog({ title, input: type, value, ph, ok: 'Save' });
const pslug = x => (x || '').toLowerCase().replace(/[^\p{L}\p{N}]+/gu, '-').replace(/^-+|-+$/g, '');
function findProject(name) { const n = name.trim().toLowerCase(), g = pslug(name); return S.projects.find(p => p.name.toLowerCase() === n) || (g && S.projects.find(p => pslug(p.name) === g)); }
const cap = s => s.charAt(0).toUpperCase() + s.slice(1);
const escRe = s => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
function nthWd(y, m, wk, wd) { if (wk >= 5) { const d = new Date(y, m + 1, 0); while (d.getDay() !== wd) d.setDate(d.getDate() - 1); return d; } const d = new Date(y, m, 1); while (d.getDay() !== wd) d.setDate(d.getDate() + 1); d.setDate(d.getDate() + 7 * (wk - 1)); return d; }
const toWorkday = k => { const d = pYmd(k); while (d.getDay() === 0 || d.getDay() === 6) d.setDate(d.getDate() + 1); return ymd(d); };
const lastDom = (y, m) => new Date(y, m + 1, 0).getDate();
function firstDate(r, from) {
  const d = pYmd(from || today());
  if (r.type === 'weekdays') { while (d.getDay() === 0 || d.getDay() === 6) d.setDate(d.getDate() + 1); }
  if (r.type === 'mwd') { let c = nthWd(d.getFullYear(), d.getMonth(), r.wk, r.wd); if (c < d) c = nthWd(d.getFullYear(), d.getMonth() + 1, r.wk, r.wd); return r.skipWe ? toWorkday(ymd(c)) : ymd(c); }
  if (r.type === 'days') { let i = 0; while (!r.days.includes(d.getDay()) && i < 8) { d.setDate(d.getDate() + 1); i++; } }
  if (r.type === 'mdays') { const L = r.mdays || []; for (let g = 0; g < 70; g++) { const ld = lastDom(d.getFullYear(), d.getMonth()), dd = d.getDate(); if (L.some(x => x >= 32 ? dd === ld : x === dd || (x > ld && dd === ld))) break; d.setDate(d.getDate() + 1); } }
  if (r.type === 'monthly' && r.dom) { const y = d.getFullYear(), m = d.getMonth(), want = r.dom >= 32 || r.dom === 'L' ? lastDom(y, m) : Math.min(r.dom, lastDom(y, m)); if (d.getDate() > want) { const y2 = m === 11 ? y + 1 : y, m2 = (m + 1) % 12; return r.skipWe ? toWorkday(ymd(new Date(y2, m2, r.dom >= 32 ? lastDom(y2, m2) : Math.min(r.dom, lastDom(y2, m2))))) : ymd(new Date(y2, m2, r.dom >= 32 ? lastDom(y2, m2) : Math.min(r.dom, lastDom(y2, m2)))); } d.setDate(want); }
  return r.skipWe ? toWorkday(ymd(d)) : ymd(d);
}
const nowHM = () => { const d = new Date(); return pad(d.getHours()) + ':' + pad(d.getMinutes()); };
function parseTask(input) {
  const r = { nag: null, title: '', date: null, time: null, endTime: null, evening: false, someday: false, priority: null, projectId: null, newProject: null, tags: [], repeat: null, reminders: [], duration: null, start: null, until: null, meeting: false, pinned: false };
  const M = '\u0001';
  input = input.replace(/\b(?:evey|evry|evrey|everey|evary|eveyr|everry|eevry|eveery|ervery|evety|evert|evrry|eery)\b/gi, 'every');
  let s = ' ' + input.replace(/\s+/g, ' ') + ' ';
  const B = '(^|[\\s,\\u0001])', E = '(?=[\\s,.!?\\u0001]|$)';
  const take = (src, fn) => { const m = s.match(new RegExp(B + src + E, 'i')); if (!m) return false; if (fn(m) === false) return false; s = s.slice(0, m.index) + m[1] + M + s.slice(m.index + m[0].length); return true; };
  const setPart = w => { w = w.toLowerCase(); if (/morning|subah/.test(w)) r.time = '09:00'; else if (/afternoon|dopahar/.test(w)) r.time = '14:00'; else if (/evening|shaam|sham/.test(w)) { r.time = '19:00'; r.evening = true; } else if (/night|raat/.test(w)) { r.time = '21:00'; r.evening = true; } };
  // meeting
  if (/^\s*(meet|mtg|meeting)\b/i.test(input)) { r.meeting = true; take('(?:meet|mtg)', m => { if (m.index !== 0) return false; }); }
  // keep reminding until done
  take('(?:nag|keep\\s+reminding|remind\\s+(?:till|until)\\s+done|until\\s+done)', () => { r.nag = 10; });
  // pin
  take('(?:pin|pinned)', m => { if (m.index === 0) return false; r.pinned = true; });
  // deadline: the last day it can be finished, apart from the day you plan to do it
  take('(?:dead\\s?line|last\\s+date)\\s*(?:(?:is|on|by|of)\\s+|[:=-]\\s*)?(' + DATEPAT + ')', m => { const d = dateFrom(m[2]); if (!d) return false; r.dl = d; }) || take('\\{\\s*(' + DATEPAT + ')\\s*\\}', m => { const d = dateFrom(m[2]); if (!d) return false; r.dl = d; });
  // reminders (up to 3)
  for (let i = 0; i < 3; i++) if (!take('remind(?:\\s+me)?\\s+(\\d+)\\s*(m|min|mins|minutes?|h|hr|hrs|hours?|d|days?)(?:\\s+(?:before|early|earlier|pehle))?', m => { const u = m[3][0].toLowerCase(); r.reminders.push(+m[2] * (u === 'h' ? 60 : u === 'd' ? 1440 : 1)); })) break;
  take('remind(?:\\s+me)?(?:\\s+on\\s+(?:the\\s+)?(?:day|time))', () => { r.reminders.push(0); });
  // "in 5 mins", "after 2 hours", "in half an hour", "10 min mein/baad": that many minutes from now
  take('(?:(?:in|after)\\s+(\\d+(?:\\.\\d+)?|an?|half\\s+an?)\\s*(m|min|mins|minutes?|h|hr|hrs|hours?)|(\\d+(?:\\.\\d+)?)\\s*(m|min|mins|minutes?|h|hr|hrs|hours?)\\s+(?:mein|me|baad|later|from\\s+now))\\b', m => {
    const q = (m[2] || m[4] || '').toLowerCase(), u = (m[3] || m[5] || '').toLowerCase();
    let n = /^half/.test(q) ? 0.5 : /^an?$/.test(q) ? 1 : +q; if (!(n > 0)) return false;
    const mins = Math.round(n * (/^h/.test(u) ? 60 : 1)); if (mins < 1 || mins > 24 * 60) return false;
    const at = new Date(Date.now() + mins * 6e4); if (at.getSeconds() > 0) at.setMinutes(at.getMinutes() + 1, 0, 0);
    r.date = ymd(at); r.time = pad(at.getHours()) + ':' + pad(at.getMinutes()); r.rel = mins;
  });
  // start / until
  take('(?:start(?:ing|s)?(?:\\s+from)?|from|beginning)\\s+(' + DATEPAT + ')', m => { const d = dateFrom(m[2]); if (!d) return false; r.start = d; r._sRaw = m[2].toLowerCase(); }) ||
    take('(' + DATEPAT + ')\\s+se', m => { const d = dateFrom(m[2]); if (!d) return false; r.start = d; });
  take('(?:until|till|upto|up\\s+to|ending(?:\\s+on)?|ends(?:\\s+on)?)\\s+(' + DATEPAT + ')(?:\\s+(?:at\\s+)?(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm))?', m => { let d = dateFrom(m[2]); if (!d) return false; if (m[3]) { const v = toHM(m[3], m[4], m[5]); if (v) r._uTime = v; } if (new RegExp("^" + MONRE + "\\s+(\\d{4}|'\\d{2})$", 'i').test(m[2].trim())) { const x = pYmd(d); d = ymd(new Date(x.getFullYear(), x.getMonth() + 1, 0)); } r.until = d; }) ||
    take('(' + DATEPAT + ')\\s+tak', m => { const d = dateFrom(m[2]); if (!d) return false; r.until = d; });
  // "from mon to fri"
  if (r.start && !r.until) take('(?:to|–|-)\\s+(' + DATEPAT + ')', m => { let d = dateFrom(m[2]); if (!d) return false; let g = 0; while (d < r.start && new RegExp('^' + WDRE + '$', 'i').test(m[2].trim()) && g++ < 2) d = addDays(d, 7); if (d < r.start) return false; r.until = d; });
  // "till dec": to the end of that month
  if (!r.until) take('(?:until|till|upto|up\\s+to)\\s+(' + MONRE + ')', m => { const mi = monIndex(m[2]); if (mi == null || mi < 0) return false; const n = new Date(); let y = n.getFullYear(); if (mi < n.getMonth()) y++; r.until = ymd(new Date(y, mi + 1, 0)); });
  // repeat
  const lead = (m, rep) => { r.repeat = rep; return m.index === 0 ? false : undefined; };
  const wkOf = w => /^(first|1)/i.test(w) ? 1 : /^(second|2)/i.test(w) ? 2 : /^(third|3)/i.test(w) ? 3 : /^(fourth|4)/i.test(w) ? 4 : 5;
  take('(?:(?:every|each|on)\\s+)?(?:the\\s+)?(first|1st|second|2nd|third|3rd|fourth|4th|last)\\s+(' + WDRE + ')\\s+(?:of\\s+|in\\s+)?(?:every|each|the|a)?\\s*month(?:ly)?', m => { r.repeat = { type: 'mwd', n: 1, wk: wkOf(m[2]), wd: wdIndex(m[3]) }; }) ||
    take('(?:every|each|har)\\s+month\\s+(?:on\\s+)?(?:the\\s+)?(first|1st|second|2nd|third|3rd|fourth|4th|last)\\s+(' + WDRE + ')', m => { r.repeat = { type: 'mwd', n: 1, wk: wkOf(m[2]), wd: wdIndex(m[3]) }; }) ||
    take('(?:every\\s+day|har\\s+din)', () => { r.repeat = { type: 'daily', n: 1 }; }) ||
    take('(?:every\\s+weekday|on\\s+weekdays)', () => { r.repeat = { type: 'weekdays' }; }) ||
    take('every\\s+(\\d+)\\s*(days?|weeks?|months?)', m => { const u = m[3][0].toLowerCase(); r.repeat = { type: u === 'd' ? 'daily' : u === 'w' ? 'weekly' : 'monthly', n: +m[2] }; }) ||
    take('every\\s+(' + WDRE + '(?:(?:\\s*(?:,|and|&)\\s*|\\s+)' + WDRE + ')*)', m => { const days = [...m[2].matchAll(new RegExp(WDRE, 'gi'))].map(x => wdIndex(x[0])); r.repeat = { type: 'days', days: [...new Set(days)].sort() }; }) ||
    take('every\\s+week', () => { r.repeat = { type: 'weekly', n: 1 }; }) ||
    take('(?:every|each)\\s+(\\d{1,2})(?:st|nd|rd|th)?((?:\\s*(?:,|and|&)\\s*\\d{1,2}(?:st|nd|rd|th)?)+)(?:\\s+of\\s+(?:every|each|the)\\s+month)?', m => { const L = [+m[2], ...[...m[3].matchAll(/\d{1,2}/g)].map(x => +x[0])].filter(n => n >= 1 && n <= 31); if (L.length < 2) return false; r.repeat = { type: 'mdays', mdays: [...new Set(L)].sort((a, b) => a - b) }; }) ||
    take('(?:every|each|har)\\s+month(?:\\s+on)?(?:\\s+the)?\\s+(\\d{1,2})(?:st|nd|rd|th)?(?!\\s*(?:am|pm|:|\\.\\d))', m => { const n = +m[2]; if (n < 1 || n > 31) return false; r.repeat = { type: 'monthly', n: 1 }; r.dom = n; }) ||
    take('(?:on\\s+)?(?:the\\s+)?(\\d{1,2})(?:st|nd|rd|th)\\s+(?:of\\s+)?(?:every|each)\\s+month', m => { const n = +m[2]; if (n < 1 || n > 31) return false; r.repeat = { type: 'monthly', n: 1 }; r.dom = n; }) ||
    take('(?:every|each)\\s+(\\d{1,2})(?:st|nd|rd|th)(?:\\s+of\\s+(?:the\\s+)?month)?', m => { const n = +m[2]; if (n < 1 || n > 31) return false; r.repeat = { type: 'monthly', n: 1 }; r.dom = n; }) ||
    take('(?:on\\s+)?(?:the\\s+)?last\\s+day\\s+of\\s+(?:every|each|the)\\s+month|(?:every|each)\\s+month\\s+(?:on\\s+)?(?:the\\s+)?last\\s+day|monthly\\s+on\\s+(?:the\\s+)?last\\s+day', () => { r.repeat = { type: 'monthly', n: 1 }; r.dom = 32; }) ||
    take('(?:monthly|every\\s+month)\\s+on\\s+(?:the\\s+)?(\\d{1,2})(?:st|nd|rd|th)?(?!\\s*(?:am|pm|:|\\.\\d))', m => { const n = +m[2]; if (n < 1 || n > 31) return false; r.repeat = { type: 'monthly', n: 1 }; r.dom = n; }) ||
    take('every\\s+month', () => { r.repeat = { type: 'monthly', n: 1 }; }) ||
    take('(?:every\\s+year|annually)', () => { r.repeat = { type: 'yearly', n: 1 }; }) ||
    take('(?:everyday|daily|roz)', m => lead(m, { type: 'daily', n: 1 })) ||
    take('weekdays', m => lead(m, { type: 'weekdays' })) ||
    take('weekly', m => lead(m, { type: 'weekly', n: 1 })) ||
    take('monthly', m => lead(m, { type: 'monthly', n: 1 })) ||
    take('yearly', m => lead(m, { type: 'yearly', n: 1 }));
  // priority, @project, #tags
  take('(?:p|!)([1-4])', m => { r.priority = +m[2]; });
  take('@([\\w-]+)', m => { const name = m[2].replace(/[-_]/g, ' '); const p = findProject(name); if (p) r.projectId = p.id; else r.newProject = cap(name); });
  let g = 0; while (g++ < 10 && take('#([\\w-]*[a-zA-Z][\\w-]*)', m => { r.tags.push(m[2].toLowerCase()); }));
  // date + part of day
  take('(today|aaj|tomorrow|tmrw|tmr|kal|this)\\s+(morning|afternoon|evening|night|subah|dopahar|shaam|sham|raat)', m => { r.date = /^(tomorrow|tmrw|tmr|kal)$/i.test(m[2]) ? addDays(today(), 1) : today(); setPart(m[3]); });
  take('tonight', () => { r.date ||= today(); setPart('night'); });
  take('in\\s+the\\s+(morning|afternoon|evening)', m => setPart(m[2]));
  take('(subah|dopahar|shaam|sham|raat)', m => setPart(m[2]));
  // time range (3pm-4pm, 15:00-16:00, 3-4pm)
  take('(?:from\\s+)?(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm)?\\s*(?:-|–|to)\\s*(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm)?', m => {
    if (!m[4] && !m[7] && !m[3] && !m[6]) return false;
    const a = toHM(m[2], m[3], m[4] || m[7], r.evening), b = toHM(m[5], m[6], m[7] || m[4], r.evening); if (!a || !b) return false;
    r.time = a; r.endTime = b > a ? b : null;
  });
  if (!r.endTime) {
    take('(?:at\\s+)?(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm)', m => { const v = toHM(m[2], m[3], m[4]); if (!v) return false; r.time = v; }) ||
      take('(?:at\\s+)?([01]?\\d|2[0-3])[:.]([0-5]\\d)', m => { r.time = toHM(m[2], m[3], null, r.evening); }) ||
      take('(\\d{1,2})\\s*baje', m => { const v = toHM(m[2], 0, null, r.evening); if (!v || +m[2] > 12) return false; r.time = v; }) ||
      take('at\\s+(\\d{1,2})', m => { if (+m[2] > 12 || +m[2] < 1) return false; r.time = toHM(m[2], 0, null, r.evening); });
  }
  // date
  if (!r.date) {
    take('(someday|kabhi)', () => { r.someday = true; }) ||
      take('(?:this\\s+)?weekend', () => { r.date = nextWeekday(6, true); }) ||
      take('(?:on\\s+|due\\s+)?(' + DATEPAT + ')', m => { const d = dateFrom(m[2]); if (!d) return false; r.date = d; });
  }
  // duration
  take('(?:for\\s+)?(\\d+(?:\\.\\d+)?)\\s*(m|min|mins|minutes|h|hr|hrs|hours)\\b', m => { const v = Math.round(+m[2] * (/^h/i.test(m[3]) ? 60 : 1)); if (v < 1 || v > 720) return false; r.duration = v; });
  // bare project name after a comma or right after a parsed word
  if (!r.projectId && !r.newProject) {
    for (const p of [...S.projects].sort((a, b) => b.name.length - a.name.length)) {
      const mm = s.match(new RegExp('([,\\u0001]\\s*)(?:in\\s+|for\\s+)?(' + escRe(p.name) + ')' + E, 'i'));
      if (mm) { r.projectId = p.id; s = s.slice(0, mm.index) + mm[1] + M + s.slice(mm.index + mm[0].length); break; }
    }
  }
  let title = s.split(M).join(' ').replace(/\s+/g, ' ').replace(/\s*,\s*/g, ', ').replace(/(,\s*)+/g, ', ').replace(/^[\s,]+|[\s,]+$/g, '');
  for (let i = 0; i < 3; i++) title = title.replace(/\s+(on|by|at|for|in|from|with|after|repeat)$/i, '').replace(r.repeat ? /\s+(?:and\s+|&\s+)?(?:repeat(?:s|ing|ed)?|recurring|it)$/i : /$^/, '').replace(/\s+(?:and|&)$/i, '').replace(/^[\s,]+|[\s,]+$/g, '');
  r.title = title ? title.charAt(0).toUpperCase() + title.slice(1) : '';
  if (r.time && r.endTime) { const [a1, a2] = r.time.split(':').map(Number), [b1, b2] = r.endTime.split(':').map(Number); r.duration ||= (b1 * 60 + b2) - (a1 * 60 + a2); }
  // "every month 15th starting nov 26": nov 26 means November 2026 here; start on the first 15th on or after it
  if (r.dom && r._sRaw) { const mm = r._sRaw.match(new RegExp('^(' + MONRE + ')\\s+(\\d{2})$', 'i')); if (mm) { const d = mkDate(1, monIndex(mm[1]), '20' + mm[2]); if (d) r.start = d; } }
  if (r.dom && r.repeat) r.repeat.dom = r.dom;
  if (r.dom) { const b = pYmd(r.start || r.date || today()); let y = b.getFullYear(), mo = b.getMonth(); const at = (yy, mm) => new Date(yy, mm, Math.min(r.dom, new Date(yy, mm + 1, 0).getDate())); let d = at(y, mo); if (d < b) d = at(y, mo + 1); r.start = ymd(d); r.date = r.start; }
  delete r._sRaw;
  if (r.start && !r.date) r.date = r.start;
  // "start today 6pm till friday 6pm": every day from the start to the end date
  if (!r.repeat && r.start && r.until && r.until > r.start) { r.repeat = { type: 'daily', n: 1 }; r.date ||= r.start || today(); r._range = true; }
  if (r._uTime && !r.time) r.time = r._uTime; delete r._uTime;
  if (r.repeat) { r.date = r._range ? r.date : firstDate(r.repeat, r.date || today()); if (r.until) r.repeat.until = r.until; if (r.repeat.type === 'monthly' && !r.repeat.dom) r.repeat.dom = pYmd(r.date).getDate(); }
  else if (r.until && !r.date) r.date = r.until;
  delete r._range;
  if (r.time && !r.date && !r.someday) r.date = r.time < nowHM() ? addDays(today(), 1) : today();
  if (r.time && !r.reminders.length && !r.meeting) r.reminders = [0];
  if (r.time && r.time >= '18:00') r.evening = true;
  r.reminders = [...new Set(r.reminders)].sort((a, b) => a - b);
  return r;
}
