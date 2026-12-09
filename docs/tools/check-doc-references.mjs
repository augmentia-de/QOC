#!/usr/bin/env node
/**
 * Active-documentation reference check.
 *
 * Docs link checking (check-docs.mjs) validates Markdown targets. This check
 * catches stale repository paths in active prose/backticks after module moves:
 * old script locations, old frontend paths and old docs directories.
 *
 * Archived/reference/historical material is intentionally excluded.
 */
import { readFileSync, readdirSync, statSync } from 'node:fs';
import { join, relative, resolve, dirname, extname } from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..', '..');
const DOCS = join(ROOT, 'docs');
const ACTIVE_ROOTS = [
  'README.md', 'FEATURES.md',
  'guides/', 'architecture/', 'operations/', 'spec/', 'templates/', 'tools/',
  'meta/README.md', 'meta/INDEX.md', 'meta/STATUS.md', 'meta/ROADMAP.md',
  'meta/open-questions.md',
  'plans/README.md', 'plans/active/', 'plans/next/',
];
const EXCLUDED_PREFIXES = [
  'archive/', 'reference/opencode/', 'reference/analysis/', 'reference/factory/',
  'reference/sdlc/', 'plans/done/', 'meta/reviews/', 'meta/HISTORY.md',
  'meta/review.md', 'temp/', 'history/', 'factory/', 'factory-spec/',
];
const REQUIRED_READMES = [
  'README.md',
  'architecture/README.md',
  'operations/README.md',
  'reference/README.md',
  'reference/opencode/README.md',
  'reference/analysis/README.md',
  'reference/factory/README.md',
  'reference/sdlc/README.md',
  'archive/README.md',
  'archive/plans/README.md',
  'archive/temp/README.md',
  'meta/reviews/README.md',
  'plans/README.md',
  'templates/README.md',
];

const STALE = [
  { re: /(^|[^A-Za-z0-9_./-])reactflow\//g, hint: 'use apps/reactflow/' },
  { re: /(^|[^A-Za-z0-9_./-])scripts\/ci\.sh/g, hint: 'use run/ci.sh' },
  { re: /(^|[^A-Za-z0-9_./-])scripts\/count-tests\.sh/g, hint: 'use run/count-tests.sh' },
  { re: /(^|[^A-Za-z0-9_./-])scripts\/check-/g, hint: 'use run/check-*' },
  { re: /docs\/config\//g, hint: 'use run/config/' },
  { re: /docs\/engineering\//g, hint: 'use docs/architecture/' },
  { re: /docs\/deployment\//g, hint: 'use docs/operations/' },
  { re: /docs\/history\//g, hint: 'use docs/reference/opencode/' },
  { re: /docs\/factory\//g, hint: 'use docs/reference/factory/' },
  { re: /docs\/factory-spec\//g, hint: 'use docs/reference/factory/spec/' },
  { re: /docs\/sdlc\//g, hint: 'use docs/reference/sdlc/' },
  { re: /docs\/temp\//g, hint: 'use docs/archive/temp/' },
  { re: /review1204\.md/g, hint: 'use docs/meta/reviews/2026-12-04-engine-review.md' },
];

function activeFiles() {
  const out = [];
  const add = (rel) => {
    const full = join(DOCS, rel);
    try {
      if (statSync(full).isFile() && extname(full).toLowerCase() === '.md') out.push(rel);
      else if (statSync(full).isDirectory()) {
        for (const entry of readdirSync(full).sort()) add(rel.replace(/\/$/, '') + '/' + entry);
      }
    } catch { /* missing optional */ }
  };
  for (const root of ACTIVE_ROOTS) add(root);
  return [...new Set(out)].filter((rel) => !EXCLUDED_PREFIXES.some((p) => rel.startsWith(p)));
}

let errors = 0;
for (const rel of REQUIRED_READMES) {
  try { statSync(join(DOCS, rel)); }
  catch { console.error(`${rel}: required section index is missing`); errors++; }
}
for (const rel of activeFiles()) {
  const text = readFileSync(join(DOCS, rel), 'utf8');
  const seen = new Set();
  for (const rule of STALE) {
    let match;
    while ((match = rule.re.exec(text)) !== null) {
      const line = text.slice(0, match.index).split('\n').length;
      const key = `${rel}:${line}:${rule.hint}`;
      if (seen.has(key)) continue;
      seen.add(key);
      console.error(`${rel}:${line}: stale path "${match[0].trim()}" — ${rule.hint}`);
      errors++;
    }
  }
}
if (errors > 0) {
  console.error(`\n${errors} stale documentation reference(s).`);
  process.exit(1);
}
console.log(`Documentation reference check passed (${activeFiles().length} active Markdown files).`);
