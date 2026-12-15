#!/usr/bin/env node
/* Finds talks the Church has published that docs/data.json doesn't have yet
   and adds them, so new talks reach the website and both apps with no store
   build (the apps fetch data.json live). Run weekly (Mondays) by
   .github/workflows/new-talks.yml, which turns any change into a pull
   request for review; safe to run by hand too.

   General Conference: reads the newest conference in data.json and the one
   after it from the Church's conference contents page, and adds any
   "general-conference-talk" tile not already present (sustainings, audit
   reports and other "business" tiles are skipped). Each talk gets its
   session, and its speaker's most recent Calling role carried forward.
   Topics, kicker quotes and citations are NOT added (no enrichment) — the
   app shows those talks fine without them.

   Devotionals: runs scripts/gather-devotionals.js and APPENDS rows whose
   page isn't already listed. Never re-sorts: shared-list links number
   devotionals by their position in data.json (DEVO_LINK_OFFSET).

   When anything is added it also regenerates the Talk of the Day schedule
   (scripts/generate-totd-schedule.js), adds a CHANGELOG line, and writes a
   pull-request description to --summary.

   Only titles, speakers and links are read — never talk text.

   Usage: node scripts/watch-new-talks.js [--cache DIR] [--summary FILE]
          [--file docs/data.json] [--skip-devotionals]
   Exit code 0 either way; prints "changed=true|false" (also appended to
   $GITHUB_OUTPUT when set). */
const fs = require('fs');
const path = require('path');
const { execFileSync } = require('child_process');

const arg = (name, dflt) => { const i = process.argv.indexOf(name); return i > -1 ? process.argv[i + 1] : dflt; };
const ROOT = path.join(__dirname, '..');
const DATA = path.resolve(arg('--file', path.join(ROOT, 'docs', 'data.json')));
const CACHE = path.resolve(arg('--cache', path.join(require('os').tmpdir(), 'findatalk-watch')));
const SUMMARY = arg('--summary', null);
const SKIP_DEVOS = process.argv.includes('--skip-devotionals');
fs.mkdirSync(CACHE, { recursive: true });

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const decode = (s) => s.replace(/<[^>]+>/g, ' ')
  .replace(/&#x27;|&#39;|&apos;/g, "'").replace(/&quot;/g, '"').replace(/&nbsp;/g, ' ')
  .replace(/&#x([0-9a-f]+);/gi, (_, h) => String.fromCodePoint(parseInt(h, 16)))
  .replace(/&#(\d+);/g, (_, d) => String.fromCodePoint(+d))
  .replace(/&amp;/g, '&').replace(/\s+/g, ' ').trim();
const HONORIFIC = /^(Elder|Sister|President|Bishop|Brother)\s+/;
const talkKey = (t) => `${t[2]}|${t[3]}|${t[4]}`;
const MONTH = { '04': 'April', '10': 'October' };

async function get(url) {
  const res = await fetch(url, { headers: { 'user-agent': 'Mozilla/5.0 (FindATalk new-talk check)' } });
  await sleep(500);
  if (res.status === 404) return null;
  if (!res.ok) throw new Error(`${url} -> HTTP ${res.status}`);
  return res.text();
}

// ---- General Conference ----------------------------------------------------
const SESSION_BY_SLUG = [
  [/^saturday-morning/, 'sat-am'],
  [/^saturday-afternoon/, 'sat-pm'],
  [/^saturday-evening/, 'sat-evening'],
  [/^sunday-morning/, 'sun-am'],
  [/^sunday-afternoon/, 'sun-pm'],
  [/priesthood/, 'priesthood'],
  [/women/, 'womens'],
];
const sessionFor = (slug) => (SESSION_BY_SLUG.find(([re]) => re.test(slug)) || [null, 'other'])[1];

// [{slug, speaker, title, session}] for each talk tile, in page order.
function parseConference(html, y, m) {
  const out = [];
  let session = 'other';
  const hrefRe = new RegExp(`href="/study/general-conference/${y}/${m}/([^"?#/]+)`);
  for (const chunk of html.split('<li data-content-type="').slice(1)) {
    const type = chunk.slice(0, chunk.indexOf('"'));
    const body = chunk.slice(0, chunk.indexOf('</li>') > -1 ? chunk.indexOf('</li>') : undefined);
    const href = hrefRe.exec(body);
    if (!href) continue;
    if (type === 'general-conference-session') { session = sessionFor(href[1]); continue; }
    if (type !== 'general-conference-talk') continue; // business, the conference itself, etc.
    const speaker = /__meta--primary">([\s\S]*?)<\/span>/.exec(body);
    const title = /body__title">([\s\S]*?)<\/div>/.exec(body);
    if (!speaker || !title) continue;
    out.push({ slug: href[1], speaker: decode(speaker[1]).replace(HONORIFIC, ''), title: decode(title[1]), session });
  }
  return out;
}

// Most recent Calling role each speaker held, from roleLookup ("Speaker|Year|Month").
function latestRoles(data) {
  const best = {};
  for (const [k, role] of Object.entries(data.roleLookup || {})) {
    const [speaker, y, m] = k.split('|');
    const when = `${y}|${m}`;
    if (!best[speaker] || when > best[speaker].when) best[speaker] = { when, role };
  }
  return best;
}

async function checkConferences(data, report) {
  const keys = new Set(data.talks.map(talkKey));
  const latest = data.talks.map((t) => `${t[2]}|${t[3]}`).sort().pop();
  const [ly, lm] = latest.split('|');
  const next = lm === '04' ? `${ly}|10` : `${+ly + 1}|04`;
  const roles = latestRoles(data);
  for (const conf of [latest, next]) {
    const [y, m] = conf.split('|');
    const html = await get(`https://www.churchofjesuschrist.org/study/general-conference/${y}/${m}?lang=eng`);
    if (!html) { console.error(`${MONTH[m]} ${y}: not published yet`); continue; }
    const tiles = parseConference(html, y, m);
    const fresh = tiles.filter((t) => !keys.has(`${+y}|${m}|${t.slug}`));
    console.error(`${MONTH[m]} ${y}: ${tiles.length} talks on the site, ${fresh.length} new`);
    if (!fresh.length) continue;
    const added = [];
    for (const t of fresh) {
      const row = [t.title, t.speaker, +y, m, t.slug];
      data.talks.push(row);
      keys.add(talkKey(row));
      data.sessionLookup[talkKey(row)] = t.session;
      const prior = roles[t.speaker];
      const roleKey = `${t.speaker}|${y}|${m}`;
      if (prior && !data.roleLookup[roleKey]) data.roleLookup[roleKey] = prior.role;
      added.push({ ...t, role: prior ? prior.role : null });
    }
    report.conferences.push({ label: `${MONTH[m]} ${y} General Conference`, total: tiles.length, added });
  }
}

// ---- Devotionals -----------------------------------------------------------
function checkDevotionals(data, report) {
  const out = execFileSync(process.execPath, [path.join(__dirname, 'gather-devotionals.js'), path.join(CACHE, 'devotionals')],
    { encoding: 'utf8', maxBuffer: 64 * 1024 * 1024, stdio: ['ignore', 'pipe', 'inherit'] });
  const found = JSON.parse(out).devotionals;
  data.devotionals = data.devotionals || [];
  const havePaths = new Set(data.devotionals.map((t) => t[6]));
  const haveKeys = new Set(data.devotionals.map(talkKey));
  const sourceName = Object.fromEntries((data.devotionalSources || []).map((s) => [s.id, s.name]));
  const known = new Set(Object.keys(sourceName));
  for (const row of found) {
    if (havePaths.has(row[6]) || !known.has(row[5])) continue;
    const r = [...row];
    while (haveKeys.has(talkKey(r))) r[4] += '-2';
    data.devotionals.push(r); // append only — see the header comment
    havePaths.add(r[6]);
    haveKeys.add(talkKey(r));
    report.devotionals.push({ source: sourceName[r[5]], year: r[2], month: r[3], title: r[0], speaker: r[1] });
  }
  console.error(`devotionals: ${found.length} on the site, ${report.devotionals.length} new`);
}

// ---- Changelog, summary ----------------------------------------------------
function changelogLines(report) {
  const n = (k) => `${k} talk${k === 1 ? '' : 's'}`;
  const lines = report.conferences.map((c) => `- Talks from the ${c.label} are now in FindATalk (${n(c.added.length)} added). The website and apps pick them up automatically; no app update needed.`);
  const groups = {};
  for (const d of report.devotionals) (groups[`${d.year} ${d.source}`] = groups[`${d.year} ${d.source}`] || []).push(d);
  for (const [label, list] of Object.entries(groups)) {
    lines.push(`- ${n(list.length)} from ${label} added under Source. The website and apps pick them up automatically; no app update needed.`);
  }
  return lines;
}

function updateChangelog(lines) {
  const file = path.join(ROOT, 'CHANGELOG.md');
  let text = fs.readFileSync(file, 'utf8');
  const start = text.indexOf('## [Unreleased]');
  if (start < 0) return;
  const nextRel = text.indexOf('\n## [', start + 1);
  let section = text.slice(start, nextRel < 0 ? undefined : nextRel);
  section = section.replace(/\n\nNothing yet\.\n?/, '\n');
  if (!/\n### Added\n/.test(section)) section = section.replace('## [Unreleased]\n', '## [Unreleased]\n\n### Added\n');
  section = section.replace(/(\n### Added\n(?:- .*\n)*)/, (m) => m + lines.join('\n') + '\n');
  if (!section.endsWith('\n\n')) section = section.replace(/\n*$/, '\n\n');
  text = text.slice(0, start) + section + (nextRel < 0 ? '' : text.slice(nextRel + 1));
  fs.writeFileSync(file, text);
}

function summary(report) {
  const out = ['New talks found on churchofjesuschrist.org. Merging this publishes them to findatalk.com and to installed apps (they fetch `data.json` live) — no store build needed.', ''];
  for (const c of report.conferences) {
    out.push(`### ${c.label} — ${c.added.length} new (${c.total} on the site)`, '', '| Session | Speaker | Title | Calling |', '|---|---|---|---|');
    for (const t of c.added) out.push(`| ${t.session} | ${t.speaker} | ${t.title} | ${t.role || '**none — new speaker, please set**'} |`);
    out.push('');
  }
  if (report.devotionals.length) {
    out.push(`### Devotionals — ${report.devotionals.length} new`, '', '| Source | Year | Speaker | Title |', '|---|---|---|---|');
    for (const d of report.devotionals) out.push(`| ${d.source} | ${d.year}${d.month !== '00' ? '-' + d.month : ''} | ${d.speaker} | ${d.title} |`);
    out.push('');
  }
  out.push('**Before merging, check:** titles and speakers look right; callings carried forward from each speaker\'s last talk are still current (anyone newly called, released, or new needs a hand edit in `roleLookup`).',
    '', 'Not included (add later if wanted): topics, kicker quotes, citations.',
    '', 'Also updated: Talk of the Day schedule (`generate-totd-schedule.js`; days already published stay frozen) and CHANGELOG.md.');
  return out.join('\n') + '\n';
}

// ---- main ------------------------------------------------------------------
(async () => {
  const raw = fs.readFileSync(DATA, 'utf8');
  const data = JSON.parse(raw);
  const report = { conferences: [], devotionals: [] };
  const errors = [];
  try { await checkConferences(data, report); } catch (e) { errors.push(`conference check failed: ${e.message}`); }
  if (!SKIP_DEVOS) { try { checkDevotionals(data, report); } catch (e) { errors.push(`devotional check failed: ${e.message}`); } }
  errors.forEach((e) => console.error(e));

  const changed = report.conferences.length > 0 || report.devotionals.length > 0;
  if (changed) {
    data.generatedAt = new Date().toISOString();
    fs.writeFileSync(DATA, JSON.stringify(data) + (raw.endsWith('\n') ? '\n' : ''));
    execFileSync(process.execPath, [path.join(__dirname, 'generate-totd-schedule.js'), '--file', DATA], { stdio: ['ignore', 'inherit', 'inherit'] });
    if (DATA === path.join(ROOT, 'docs', 'data.json')) updateChangelog(changelogLines(report));
    if (SUMMARY) fs.writeFileSync(SUMMARY, summary(report));
  }
  const line = `changed=${changed}`;
  console.log(line);
  if (process.env.GITHUB_OUTPUT) fs.appendFileSync(process.env.GITHUB_OUTPUT, line + '\n' + `failed=${errors.length > 0 && !changed}\n`);
  if (errors.length && !changed) process.exitCode = 1; // nothing found AND a check broke: let the run go red
})();
