#!/usr/bin/env node
/* Lists the talks in each devotional "source" (idea 93) from the Church's
   public content service, writing docs-ready entries to stdout as JSON.
   Only titles, speakers and links are read — never talk text. Responses are
   cached in the scratch folder given as argv[2] so reruns are polite.
   Usage: node scripts/gather-devotionals.js <cache-dir> [docs/data.json]
   The data.json (merge) form rewrites `devotionals` in sorted order — only
   for a first import. Live data is append-only (shared-list links number
   devotionals by position): add new ones with scripts/watch-new-talks.js. */
const fs = require('fs');
const path = require('path');
const CACHE = process.argv[2] || '.cache';
fs.mkdirSync(CACHE, { recursive: true });
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const clean = (s) => s.replace(/<[^>]+>/g, ' ').replace(/&#x27;|&#39;/g, "'").replace(/&#x([0-9a-f]+);/gi, (_, h) => String.fromCodePoint(parseInt(h, 16))).replace(/&amp;/g, '&').replace(/&quot;/g, '"').replace(/\s+/g, ' ').trim();

async function cached(key, url, headers) {
  const f = path.join(CACHE, key.replace(/[^A-Za-z0-9._-]/g, '_'));
  if (fs.existsSync(f)) return fs.readFileSync(f, 'utf8');
  const res = await fetch(url, { headers: { 'user-agent': 'Mozilla/5.0', ...headers } });
  const text = res.ok ? await res.text() : '';
  fs.writeFileSync(f, text);
  await sleep(400);
  return text;
}
const betaPage = (p) => cached('beta' + p, `https://beta.churchofjesuschrist.org/study${p}?lang=eng`);
// The Church's study content API (/study/api/v3/language-pages) was retired
// in Dec 2026, so read the same fields from the public page itself: its
// title, its talk tiles, and its JSON-LD (author). Same shape as before.
async function manifest(uri) {
  const html = await cached('page' + uri, `https://www.churchofjesuschrist.org/study${uri}?lang=eng`);
  if (!html) return null;
  const title = /<meta property="og:title" content="([^"]*)"/.exec(html) || /<title>([^<]*)/.exec(html);
  const ld = /<script type="application\/ld\+json">([\s\S]*?)<\/script>/.exec(html);
  return { meta: { title: title ? clean(title[1]) : '', structuredData: ld ? ld[1] : '{}' }, content: { body: html } };
}
const hrefs = (html, re) => [...new Set([...html.matchAll(/href="(\/study\/[^"?]+)/g)].map((m) => m[1].replace(/^\/study/, '')).filter((h) => re.test(h)))];

// One entry per event page: { uri, source }.
async function events() {
  const idx = '/videos-and-images/broadcasts-and-devotionals';
  const out = [];
  const add = (source, list) => list.forEach((uri) => out.push({ source, uri }));
  add('christmas', hrefs(await betaPage(idx + '/christmas-devotionals'), /^\/broadcasts\/.*christmas-devotional\/\d{4}\//));
  add('rs', hrefs(await betaPage(idx + '/relief-society-devotionals'), /^\/broadcasts\/.*\/\d{4}\/\d\d/));
  add('bw', hrefs(await betaPage(idx + '/byu-womens-conference'), /^\/broadcasts\/(?!.*video)/));
  const ya = await betaPage(idx + '/devotionals-for-young-adults');
  add('ya', hrefs(ya, /^\/broadcasts\/article\/(ces|worldwide)-devotionals\//));
  for (const sub of hrefs(ya, /devotionals-for-young-adults\/(\d{4}-devotionals|2001-2010|other-devotionals)$/)) {
    add('ya', hrefs(await betaPage(sub), /^\/broadcasts\/(?!.*video)/));
  }
  return out;
}

function items(html) {
  const list = [];
  // Current markup: <li data-content-type="..."> ... href ... __meta--primary (speaker) ... body__title (title)
  for (const chunk of html.split('<li data-content-type="').slice(1)) {
    const body = chunk.slice(0, chunk.indexOf('</li>') > -1 ? chunk.indexOf('</li>') : undefined);
    const href = /href="(\/study\/[^"?#]+)/.exec(body);
    const title = /body__title">([\s\S]*?)<\/div>/.exec(body);
    if (!href || !title) continue;
    const meta = /__meta--primary">([\s\S]*?)<\/span>/.exec(body);
    list.push({ path: href[1].replace(/^\/study/, ''), speaker: meta ? clean(meta[1]) : '', title: clean(title[1]) });
  }
  if (list.length) return list;
  // Older markup: <a href=... class="list-tile"><p class="primaryMeta">Speaker</p><p class="title">Title</p>
  for (const m of html.matchAll(/<a href="(\/study\/[^"?]+)[^"]*" class="list-tile">(.*?)<\/a>/gs)) {
    const meta = /<p class="primaryMeta">(.*?)<\/p>/s.exec(m[2]);
    const title = /<p class="title">(.*?)<\/p>/s.exec(m[2]);
    if (title) list.push({ path: m[1].replace(/^\/study/, ''), speaker: meta ? clean(meta[1]) : '', title: clean(title[1]) });
  }
  return list;
}

const MONTHS = ['January','February','March','April','May','June','July','August','September','October','November','December'];
const HONORIFIC = /\b(Elder|Sister|President|Bishop|Brother)\s+/g;
const normSpeaker = (s) => s.replace(HONORIFIC, '').replace(/\s+/g, ' ').trim();
const isFull = (it, ev) => /(^|[-/])(\d+-)?full(-|$)/.test(it.path.split('/').pop()) || /^full (devotional|session|broadcast)$/i.test(it.title) || it.title === ev.title;

async function authorOf(p) {
  const m = await manifest(p);
  try { const a = JSON.parse(m.meta.structuredData).mainEntity.author; return normSpeaker(clean([].concat(a).map((x) => x.name).join(', '))); } catch (e) { return ''; }
}
// Year and month an event belongs to ('00' when only the year is known).
function eventDate(ev, m) {
  const t = m.meta.title || '';
  const tm = new RegExp('(' + MONTHS.join('|') + ')\\s+(\\d{4})').exec(t);
  if (tm) return { y: +tm[2], m: String(MONTHS.indexOf(tm[1]) + 1).padStart(2, '0') };
  if (ev.source === 'christmas') return { y: +(/(\d{4})/.exec(ev.uri) || [])[1], m: '12' };
  if (/article\/(ces|worldwide)-devotionals/.test(ev.uri)) return { y: +(/(\d{4})/.exec(ev.uri) || [])[1], m: '00' };
  const um = /\/(\d{4})\/(\d\d)/.exec(ev.uri);
  if (um && +um[2] >= 1 && +um[2] <= 12) return { y: +um[1], m: um[2] };
  const y = /(\d{4})/.exec(ev.uri);
  return { y: y ? +y[1] : null, m: '00' };
}

(async () => {
  const seen = new Set();
  const out = [];
  let order = 0;
  const SRC_ORDER = ['christmas', 'rs', 'bw', 'ya'];
  const ID = { christmas: 'xm', rs: 'rs', bw: 'bw', ya: 'ya' };
  for (const ev of await events()) {
    if (seen.has(ev.uri)) continue;
    seen.add(ev.uri);
    const m = await manifest(ev.uri);
    if (!m || !m.content) { console.error('no manifest', ev.uri); continue; }
    const date = eventDate(ev, m);
    let list = items(m.content.body || '').filter((it) => !isFull(it, { title: m.meta.title }) && it.speaker !== 'Introduction Video' && !/^announcement$/i.test(it.title));
    if (!list.length) list = [{ path: ev.uri, speaker: '', title: m.meta.title }]; // a single-talk page
    const byPath = new Map();
    for (const it of list) {
      if (byPath.has(it.path)) { const prev = byPath.get(it.path); if (it.speaker && !prev.speaker.includes(it.speaker)) prev.speaker += ', ' + it.speaker; } else byPath.set(it.path, { ...it });
    }
    let n = 0;
    for (const it of byPath.values()) {
      let speaker = normSpeaker(it.speaker);
      if (!speaker) speaker = await authorOf(it.path);
      if (!speaker) { console.error('dropped (no speaker found):', it.title); continue; }
      out.push({ ord: order++, n: n++, source: ev.source, y: date.y, m: date.m, title: it.title, speaker, path: it.path.replace(/^\//, ''), event: m.meta.title });
    }
  }
  out.sort((a, b) => a.y - b.y || a.m.localeCompare(b.m) || SRC_ORDER.indexOf(a.source) - SRC_ORDER.indexOf(b.source) || a.ord - b.ord);
  const keys = new Set();
  const devotionals = out.map((e) => {
    let slug = ID[e.source] + '.' + e.path.split('/').pop().replace(/[^A-Za-z0-9._-]/g, '').slice(0, 60);
    while (keys.has(`${e.y}|${e.m}|${slug}`)) slug += '-2';
    keys.add(`${e.y}|${e.m}|${slug}`);
    return [e.title, e.speaker, e.y, e.m, slug, ID[e.source], e.path];
  });
  const sources = [
    { id: 'xm', name: 'Christmas Devotionals', eventLabel: '{y} Christmas Devotional', monthly: false },
    { id: 'rs', name: 'Relief Society Devotionals', eventLabel: '{y} Relief Society Devotional', monthly: false },
    { id: 'bw', name: "BYU Women’s Conference", eventLabel: "{y} BYU Women’s Conference", monthly: false },
    { id: 'ya', name: 'Devotionals for Young Adults', eventLabel: '{m} {y} Young Adult Devotional', eventLabelNoMonth: '{y} Young Adult Devotionals', monthly: true },
  ];
  // With a data.json path as argv[3], merge straight into it (and stamp
  // generatedAt so installed apps re-fetch); otherwise print for review.
  if (process.argv[3]) {
    const file = process.argv[3];
    const raw = fs.readFileSync(file, 'utf8');
    const data = JSON.parse(raw);
    data.devotionals = devotionals;
    data.devotionalSources = sources;
    data.generatedAt = new Date().toISOString();
    fs.writeFileSync(file, JSON.stringify(data) + (raw.endsWith('\n') ? '\n' : ''));
    console.error(`wrote ${devotionals.length} devotional talks to ${file}`);
  } else {
    process.stdout.write(JSON.stringify({ sources, devotionals }, null, 1));
  }
})();
