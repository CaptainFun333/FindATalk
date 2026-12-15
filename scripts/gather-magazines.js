#!/usr/bin/env node
/* Lists Church-magazine articles written by Church leaders (idea 94) from
   churchofjesuschrist.org, writing docs-ready entries as JSON. Only titles,
   bylines and short "adapted from" notes are read, never stored text.
   Every page result is cached in the scratch folder given as argv[2], so
   reruns are polite and resumable.

   Usage:
     node scripts/gather-magazines.js <cache-dir>                 # print a review report
     node scripts/gather-magazines.js <cache-dir> docs/data.json  # append new entries

   Kept: articles whose byline names a General Authority, general officer
   or BYU president (by calling in the byline; with no calling, only an
   author who has spoken in general conference).
   Left out: anything adapted from general conference, from a source the app
   already has (Christmas, Relief Society, BYU Women's Conference, Young
   Adult/CES devotionals), or from a BYU (Provo) devotional, forum or
   fireside; anything whose title and speaker match a conference talk;
   Liahona local pages; unsigned features. */
const fs = require('fs');
const path = require('path');
const zlib = require('zlib');

const CACHE = process.argv[2] || '.cache-magazines';
const DATA = process.argv[3] || null;
fs.mkdirSync(CACHE, { recursive: true });
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const THIS_YEAR = new Date().getFullYear();

const MAGS = [
  { id: 'en', uri: 'ensign', from: 1971, to: 2020, name: 'Ensign', label: '{m} {y} Ensign' },
  { id: 'li', uri: 'liahona', from: 2021, to: THIS_YEAR, name: 'Liahona', label: '{m} {y} Liahona' },
  { id: 'ne', uri: 'new-era', from: 1971, to: 2020, name: 'New Era', label: '{m} {y} New Era' },
  { id: 'fy', uri: 'ftsoy', from: 2021, to: THIS_YEAR, name: 'For the Strength of Youth', label: '{m} {y} For the Strength of Youth' },
  { id: 'fr', uri: 'friend', from: 1971, to: THIS_YEAR, name: 'Friend', label: '{m} {y} Friend' },
];

// ---------- fetching + cache ----------
const decode = (h) => h.replace(/\\u003c/g, '<').replace(/\\u003e/g, '>').replace(/\\u0026/g, '&').replace(/\\"/g, '"').replace(/\\n/g, '\n');
const ENT = { amp: '&', quot: '"', apos: "'", nbsp: ' ', '#39': "'", '#x27': "'", '#xa0': ' ' };
const clean = (s) => s.replace(/<[^>]+>/g, ' ').replace(/&(#x?[0-9a-f]+|\w+);/gi, (m, e) => ENT[e.toLowerCase()] ?? (e[0] === '#' ? String.fromCodePoint(e[1] === 'x' ? parseInt(e.slice(2), 16) : +e.slice(1)) : m)).replace(/\s+/g, ' ').trim();
const cacheFile = (key) => path.join(CACHE, key.replace(/[^A-Za-z0-9._-]/g, '_') + '.json');

async function page(uri) {
  for (let attempt = 0; attempt < 4; attempt++) {
    try {
      const res = await fetch(`https://www.churchofjesuschrist.org/study${uri}?lang=eng`, { headers: { 'user-agent': 'Mozilla/5.0' } });
      if (res.status === 404) return null;
      if (res.ok) return decode(await res.text());
    } catch (e) { /* retry */ }
    await sleep(2000 * (attempt + 1));
  }
  throw new Error('fetch failed: ' + uri);
}
async function cached(key, fn) {
  const f = cacheFile(key);
  if (fs.existsSync(f)) return JSON.parse(fs.readFileSync(f, 'utf8'));
  const v = await fn();
  fs.writeFileSync(f, JSON.stringify(v));
  return v;
}
// Small worker pool: at most 3 requests in flight, with a pause after each.
async function pool(items, n, fn) {
  const out = new Array(items.length);
  let i = 0;
  await Promise.all(Array.from({ length: n }, async () => {
    while (i < items.length) { const k = i++; out[k] = await fn(items[k], k); }
  }));
  return out;
}

// ---------- parsing ----------
function issueTiles(h) {
  if (!h || !/<title>/.test(h)) return null;
  const seen = new Set();
  const list = [];
  for (const m of h.matchAll(/<a href="(\/[^"?]+)[^"]*" class="list-tile">(.*?)<\/a>/gs)) {
    if (seen.has(m[1])) continue;
    seen.add(m[1]);
    const meta = /<p class="primaryMeta">(.*?)<\/p>/s.exec(m[2]);
    const title = /<p class="title">(.*?)<\/p>/s.exec(m[2]);
    list.push({ path: m[1], meta: meta ? clean(meta[1]) : '', title: title ? clean(title[1]) : '' });
  }
  return list;
}
// Just the <article> element, kept (compressed) in the cache so the rules
// below can change without fetching again.
function articleHtml(h) {
  if (!h) return null;
  const a = h.indexOf('<article');
  return a >= 0 ? h.slice(a, h.indexOf('</article>', a) + 10) : '';
}
function articleInfo(art) {
  if (art == null) return null;
  const byline = /<div[^>]*class="byline"[^>]*>(.*?)<\/div>/s.exec(art);
  const names = [...art.matchAll(/<p[^>]*class="author-name"[^>]*>(.*?)<\/p>/gs)].map((m) => clean(m[1]));
  const roles = [...art.matchAll(/<p[^>]*class="author-role"[^>]*>(.*?)<\/p>/gs)].map((m) => clean(m[1]));
  const text = clean(art);
  // Keep only sentences that say where the piece came from — enough to skip
  // duplicates, nothing more.
  const notes = [...text.matchAll(/(?:^|[.(\]”]\s*|\s)((?:adapted from|excerpts? from|taken from|this article (?:is|was) adapted|from (?:an?|the) (?:\w+ ){0,3}(?:address|talk|devotional|fireside|message|sermon|speech|commencement|remarks|broadcast|conference|session|meeting|interview))\b.{0,220})/gi)].map((m) => m[1].trim()).slice(0, 6);
  return { byline: byline ? clean(byline[1]) : '', names, roles, notes };
}

// ---------- who counts as a leader ----------
const norm = (s) => s.normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase().replace(/[.,’'"]/g, '').replace(/\b(jr|sr)\b/g, '').replace(/\s+/g, ' ').trim();
const HONOR = /^(?:a message from\s+|answers from\s+|presented by\s+)?(?:by\s+)?(?:from an interview with\s+|as told to\s+)?(?:(?:president|elder|sister|bishop|brother|dr)\.?\s+)?/i;
const LEADER_ROLE = /first presidency|quorum of the twelve|twelve apostles|council of the twelve|assistants? to the (?:quorum of the )?twelve|first council of the seventy|(?:quorums?|presidency) of the seventy|\bof the seventy\b|general authority|presiding bishop|presiding patriarch|patriarch to the church|president of the church|general president|general presidency|general (?:relief society|primary|young women|young men|sunday school|ymmia|ywmia)|(?:relief society|primary|young women|young men|sunday school|aaronic priesthood mia|ymmia|ywmia)(?: general)? (?:president|presidency)|president of brigham young university(?!\s*[–—-])|(?<!assistant )church historian|church commissioner of education/i;
const NOT_LEADER = /area seventy|area authority|regional representative|general board|secretary to the first presidency|(?:stake|mission|temple|district|ward|branch) president(?!.*(?:first presidency|twelve|seventy))/i;
const BYU_PRESIDENTS = ['Ernest L. Wilkinson', 'Dallin H. Oaks', 'Jeffrey R. Holland', 'Rex E. Lee', 'Merrill J. Bateman', 'Cecil O. Samuelson', 'Kevin J Worthen', 'C. Shane Reese'];

function buildLeaders(data) {
  const first = new Map(); // norm name -> { name, firstYear }
  for (const t of data.talks) {
    const k = norm(t[1]);
    const e = first.get(k);
    if (!e || t[2] < e.firstYear) first.set(k, { name: t[1], firstYear: t[2] });
  }
  for (const n of BYU_PRESIDENTS) if (!first.has(norm(n))) first.set(norm(n), { name: n, firstYear: 0 });
  const surname = new Map(); // "first last" without middle initials -> canonical
  for (const [k, v] of first) {
    const w = k.split(' ').filter((x) => x.length > 1);
    const key = w[0] + ' ' + w[w.length - 1];
    surname.set(key, surname.has(key) && surname.get(key) !== v ? null : v);
  }
  // Canonical leader names found anywhere in a byline, in the order they appear.
  const scanList = [...first.values()].map((v) => ({ v, re: new RegExp('\\b' + norm(v.name).replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + '\\b') }));
  return {
    scan(text) {
      const t = norm(text);
      return scanList.map(({ v, re }) => { const m = re.exec(t); return m ? { v, at: m.index } : null; })
        .filter(Boolean).sort((a, b) => a.at - b.at).map((x) => x.v)
        .filter((v, i, arr) => arr.indexOf(v) === i);
    },
    find(name) {
      const k = norm(name);
      if (first.has(k)) return first.get(k);
      const w = k.split(' ').filter((x) => x.length > 1);
      return w.length >= 2 ? surname.get(w[0] + ' ' + w[w.length - 1]) || null : null;
    },
  };
}

// "By Elder Boyd K. Packer of the Quorum of the Twelve Apostles" -> { names, role }
function splitByline(info) {
  if (info.names.length) return { names: info.names.map((n) => n.replace(HONOR, '').trim()), role: info.roles.join('; ') };
  let b = info.byline.replace(/\s*;\s*by\s+.*$/i, ''); // Friend to Friend: "...; by <writer>"
  b = b.replace(HONOR, '');
  const m = /^(.*?)(?:,\s*|\s+)((?:of|first|second|third|counselor|president|member|assistant|acting|emeritus|presiding|general|former|currently|recently|relief|primary|young|sunday)\b.*)$/i.exec(b);
  const who = (m ? m[1] : b).replace(/,\s*$/, '');
  return { names: who.split(/\s+and\s+|\s*&\s*/).map((n) => n.replace(HONOR, '').trim()).filter(Boolean), role: m ? m[2] : '' };
}

// ---------- duplicates ----------
const MONTHS3 = 'jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec';
const DUP_NOTE = [
  // A reprint of another Church-magazine article (the original is in this list already, or is a conference talk).
  /^(?:adapted from|excerpts? from|taken from)[^|]*\b(?:ensign|liahona|new era|friend|for the strength of youth|conference report)\b/i,
  /general conference|annual conference|semiannual|(?:saturday|sunday) (?:morning|afternoon|evening) session|priesthood (?:session|meeting)|general (?:women['’]s|relief society|young women) (?:session|meeting|broadcast)|conference (?:address|talk)/i,
  /christmas devotional|relief society devotional|women['’]s conference|(?:ces|church educational system|(?<!pathway )worldwide) (?:devotional|fireside)|devotional for young adults|young adult devotional/i,
];
// BYU (Provo) only — BYU–Idaho, BYU–Hawaii and Ricks College stay in.
const BYU_PROVO = /(?:brigham young university|\bbyu\b)(?!\s*[–—-]\s*(?:idaho|hawaii|pathway))(?![^.]{0,20}(?:idaho|hawaii|pathway))[^.]{0,80}(?:devotional|forum|fireside|commencement|speeches|address)|(?:devotional|forum|fireside|commencement|address)[^.]{0,80}(?:brigham young university|\bbyu\b)(?!\s*[–—-]\s*(?:idaho|hawaii|pathway))(?![^.]{0,20}(?:idaho|hawaii|pathway))|speeches\.byu\.edu/i;
const SKIP_PATH = /\/(?:contents|comment|poetry|news-of-the-church|local-pages|[a-z]{3}-eng-local-pages|latter-day-saint-voices|mormon-journal|random-sampler|funstuf|for-little-friends|mormonad|fyi-for-your-info|q-and-a|letters|church-news|update|lds-scene|general-conference-is-for-you|general-conference-highlights|[a-z0-9-]*conference-notebook|(?:april|october)-\d{4}-general-conference)(?:\/|$)|local-news-\d+$/;

function titleKey(s) { return norm(s).replace(/[^a-z0-9 ]/g, '').replace(/^(the|a|an) /, ''); }

(async () => {
  const data = JSON.parse(fs.readFileSync(DATA || path.join(__dirname, '../docs/data.json'), 'utf8'));
  const leaders = buildLeaders(data);
  const confTitles = new Map(); // titleKey -> [speaker norms]
  for (const t of [...data.talks, ...(data.devotionals || [])]) {
    const k = titleKey(t[0]);
    if (!confTitles.has(k)) confTitles.set(k, []);
    confTitles.get(k).push(norm(t[1]));
  }
  const quotedConf = (notes) => [...notes.matchAll(/^(?:adapted from|excerpts? from|taken from)\s*[“"]([^”"]+)[”"]/gim)].some((m) => confTitles.has(titleKey(m[1])));
  const isDupTitle = (title, speakers) => {
    const s = confTitles.get(titleKey(title));
    if (!s) return false;
    if (!speakers.length) return true;
    return speakers.some((sp) => s.some((x) => x === norm(sp) || x.split(' ').pop() === norm(sp).split(' ').pop()));
  };

  // ONLY=en:1990,li:2023 limits a test run to those magazine-years.
  const only = process.env.ONLY ? process.env.ONLY.split(',') : null;
  const issues = [];
  for (const mag of MAGS) for (let y = mag.from; y <= mag.to; y++) if (!only || only.includes(`${mag.id}:${y}`)) for (let m = 1; m <= 12; m++) issues.push({ mag, y, m: String(m).padStart(2, '0') });

  let done = 0;
  const issueLists = await pool(issues, 3, async (iss) => {
    const uri = `/${iss.mag.uri}/${iss.y}/${iss.m}`;
    // An issue not published yet (or this month's, still filling in) is never
    // cached, so a later run picks it up.
    const recent = iss.y * 12 + +iss.m >= new Date().getFullYear() * 12 + new Date().getMonth();
    const f = cacheFile('issue' + uri);
    if (recent && fs.existsSync(f)) fs.unlinkSync(f);
    const tiles = await cached('issue' + uri, async () => { const t = issueTiles(await page(uri)); await sleep(300); return t; });
    if (recent) fs.unlinkSync(f);
    if (++done % 50 === 0) console.error(`issues ${done}/${issues.length}`);
    return tiles;
  });

  // Candidates: tiles worth opening. A conference issue (five or more
  // titles that match conference talks) is skipped whole.
  const cands = [];
  issues.forEach((iss, i) => {
    const tiles = issueLists[i];
    if (!tiles) return;
    if (tiles.filter((t) => confTitles.has(titleKey(t.title))).length >= 5) return;
    for (const t of tiles) {
      const p = t.path.replace(/^\/study/, '');
      if (!p.startsWith(`/${iss.mag.uri}/${iss.y}/${iss.m}/`) || SKIP_PATH.test(p)) continue;
      const metaNames = t.meta ? t.meta.split(/\s+and\s+|,\s*/) : [];
      const metaLeader = metaNames.some((n) => leaders.find(n));
      // A named non-leader author is skipped without opening the page, except
      // in 2021+ issues, where the tile line is often a section label.
      if (t.meta && !metaLeader && iss.y < 2021) continue;
      if (isDupTitle(t.title, metaLeader ? metaNames : [])) continue;
      cands.push({ ...iss, path: p, title: t.title, meta: t.meta });
    }
  });
  console.error(`${cands.length} articles to check`);

  done = 0;
  const infos = await pool(cands, 3, async (c) => {
    const f = cacheFile('art' + c.path).replace(/\.json$/, '.html.gz');
    let art;
    if (fs.existsSync(f)) art = zlib.gunzipSync(fs.readFileSync(f)).toString();
    else {
      const h = await page(c.path);
      art = h ? articleHtml(h) : '\u0000missing';
      fs.writeFileSync(f, zlib.gzipSync(art));
      await sleep(300);
    }
    const info = art === '\u0000missing' ? null : articleInfo(art);
    if (++done % 200 === 0) console.error(`articles ${done}/${cands.length}`);
    return info;
  });

  const kept = [], dropped = [];
  cands.forEach((c, i) => {
    const info = infos[i];
    if (!info) return dropped.push({ ...c, why: 'no page' });
    const split = splitByline(info);
    const role = split.role;
    const fullByline = info.byline || info.names.join(' ');
    const scanned = leaders.scan(fullByline);
    // Trim stray trailing words ("Susan H. Porter Primary") until a known leader matches.
    let names = scanned.length ? scanned.map((v) => v.name) : split.names.map((n) => {
      const w = n.split(' ');
      for (let k = w.length; k >= 2; k--) { const f = leaders.find(w.slice(0, k).join(' ')); if (f) return w.slice(0, k).join(' '); }
      return n;
    });
    // A spouse writing with a leader ("Elder Dale G. Renlund and Sister Ruth L. Renlund").
    if (names.length === 1 && split.names.length === 2) {
      const other = split.names.find((n) => norm(n) !== norm(names[0]) && !leaders.find(n));
      if (other && norm(other).split(' ').pop() === norm(names[0]).split(' ').pop()) names.push(other.replace(/\s+(?:elder|sister|president)\b.*$/i, ''));
    }
    const notes = info.notes.join(' | ');
    const found = names.map((n) => leaders.find(n));
    let ok = false, why = '';
    if (!names.length || !info.byline && !info.names.length) why = 'no byline';
    else if (/^[—–-]?\s*(?:from|by|a message from)\s+the\b/i.test(fullByline) || /\bstaff\b/i.test(fullByline) && !scanned.length) why = 'group byline: ' + fullByline;
    else if (/conference notebook|^what[’']s inside$|^contents$/i.test(c.title)) why = 'excerpt collection';
    // Joint pieces are fine when every author was a leader then (a presidency
    // writing together); a panel or Q&A with other contributors is not.
    else if (scanned.length > 3 || scanned.some((v) => c.y < v.firstYear) && scanned.length > 1) why = 'compilation: ' + scanned.map((v) => v.name).join(', ');
    else if (scanned.length >= 1 && split.names.length > scanned.length + (names.length > scanned.length ? 1 : 0) && split.names.length > 2) why = 'compilation: ' + split.names.join(', ');
    else if (names.length > 2) why = 'compilation: ' + names.join(', ');
    else if (/^the\b|presidency|board|committee|staff/i.test(names[0])) why = 'group byline: ' + names[0];
    else if (role && NOT_LEADER.test(role) && !LEADER_ROLE.test(role.replace(NOT_LEADER, ''))) why = 'not a leader role: ' + role;
    else if (role && LEADER_ROLE.test(role)) ok = true;
    else if (found[0] && c.y >= found[0].firstYear) ok = true;
    else why = 'not a leader: ' + info.byline;
    if (ok && (info.notes.some((n) => DUP_NOTE.some((re) => re.test(n))) || quotedConf(notes.replace(/ \| /g, '\n')))) { ok = false; why = 'adapted from a source we have: ' + notes; }
    if (ok && BYU_PROVO.test(notes)) { ok = false; why = 'adapted from a BYU devotional: ' + notes; }
    const speaker = names.map((n, j) => (found[j] ? found[j].name : n)).join(', ');
    if (ok && isDupTitle(c.title, names)) { ok = false; why = 'same as a conference talk'; }
    (ok ? kept : dropped).push({ ...c, speaker, byline: info.byline, role, notes, why });
  });

  const order = Object.fromEntries(MAGS.map((m, i) => [m.id, i]));
  kept.sort((a, b) => a.y - b.y || a.m.localeCompare(b.m) || order[a.mag.id] - order[b.mag.id]);
  console.error(`kept ${kept.length}, dropped ${dropped.length}`);
  for (const mag of MAGS) console.error(`  ${mag.name}: ${kept.filter((k) => k.mag.id === mag.id).length}`);

  const sources = MAGS.map((m) => ({ id: m.id, name: m.name, eventLabel: m.label, monthly: true, kind: 'magazine' }));
  if (!DATA) {
    fs.writeFileSync(path.join(CACHE, '_report.json'), JSON.stringify({ kept, dropped }, null, 1));
    console.error('review report: ' + path.join(CACHE, '_report.json'));
    return;
  }
  // Append only: shared-list links address devotionals by position.
  const raw = fs.readFileSync(DATA, 'utf8');
  const out = JSON.parse(raw);
  out.devotionals = out.devotionals || [];
  const have = new Set(out.devotionals.map((t) => t[6]));
  const keys = new Set(out.devotionals.map((t) => `${t[2]}|${t[3]}|${t[4]}`));
  let added = 0;
  for (const k of kept) {
    const sitePath = k.path.replace(/^\//, '');
    if (have.has(sitePath)) continue;
    let slug = k.mag.id + '.' + sitePath.split('/').pop().replace(/[^A-Za-z0-9._-]/g, '').slice(0, 60);
    while (keys.has(`${k.y}|${k.m}|${slug}`)) slug += '-2';
    keys.add(`${k.y}|${k.m}|${slug}`);
    out.devotionals.push([k.title, k.speaker, k.y, k.m, slug, k.mag.id, sitePath]);
    added++;
  }
  const srcIds = new Set((out.devotionalSources || []).map((s) => s.id));
  out.devotionalSources = [...(out.devotionalSources || []), ...sources.filter((s) => !srcIds.has(s.id))];
  out.generatedAt = new Date().toISOString();
  fs.writeFileSync(DATA, JSON.stringify(out) + (raw.endsWith('\n') ? '\n' : ''));
  console.error(`appended ${added} magazine articles to ${DATA}`);
})().catch((e) => { console.error(e); process.exit(1); });
