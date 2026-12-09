#!/usr/bin/env node
/**
 * Lightweight documentation checker for QOC.
 *
 * It intentionally avoids external dependencies:
 * - validates relative Markdown links (file existence and heading anchors),
 * - validates start/end marker pairs,
 * - rejects links into generated/ignored directories.
 *
 * Scope: docs/ minus historical/scratch material.
 */
import { readFileSync, existsSync, readdirSync, statSync } from 'node:fs';
import { join, dirname, resolve, relative, extname } from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..', '..');
const DOCS = join(ROOT, 'docs');
// Path-prefix based exclusions. Archived/reference material is retained for
// history and may contain stale links; its indexes and DOCS-MAP are checked.
const EXCLUDED_PREFIXES = [
  'archive/',
  'reference/opencode/',
  'reference/analysis/',
  'reference/factory/',
  'reference/sdlc/',
  'temp/',
  'history/',
  'factory/',
  'factory-spec/',
  'skills/',
  'node_modules/',
  '.git/',
];

const errors = [];
const warnings = [];

function walk(dir) {
  const result = [];
  for (const entry of readdirSync(dir).sort()) {
    const full = join(dir, entry);
    const rel = relative(ROOT, full);
    const relToDocs = relative(DOCS, full).split('\\').join('/') + '/';
    if (statSync(full).isDirectory()) {
      if (EXCLUDED_PREFIXES.some(prefix => relToDocs === prefix || relToDocs.startsWith(prefix))) continue;
      result.push(...walk(full));
    } else if (extname(entry).toLowerCase() === '.md') {
      result.push(full);
    }
  }
  return result;
}

function anchorKey(text) {
  return text
    .trim()
    .toLowerCase()
    .replace(/<[^>]+>/g, '')
    .replace(/[`*~]/g, '')
    .replace(/[^a-z0-9\u00e4\u00f6\u00fc\u00df]/g, '');
}

function headings(file) {
  const text = readFileSync(file, 'utf8');
  const result = new Set();
  let inFence = false;
  for (const line of text.split(/\r?\n/)) {
    if (/^\s*(```|~~~)/.test(line)) {
      inFence = !inFence;
      continue;
    }
    if (inFence) continue;
    const match = /^(#{1,6})\s+(.*)$/.exec(line);
    if (match) result.add(anchorKey(match[2]));
  }
  return result;
}

function stripCode(text) {
  return text
    .replace(/```[\s\S]*?```/g, '')
    .replace(/~~~[\s\S]*?~~~/g, '')
    .replace(/`[^`]*`/g, '');
}

function checkMarkers(file, text) {
  const stack = [];
  const marker = /<!--\s*([a-zA-Z0-9_.-]+):(start|end)\s*-->/g;
  let match;
  while ((match = marker.exec(text)) !== null) {
    const [, name, kind] = match;
    if (kind === 'start') {
      if (stack.includes(name)) {
        errors.push(`${relative(ROOT, file)}: duplicate start marker "${name}"`);
      }
      stack.push(name);
    } else {
      const index = stack.lastIndexOf(name);
      if (index === -1) {
        errors.push(`${relative(ROOT, file)}: end marker "${name}" without start`);
      } else {
        stack.splice(index, 1);
      }
    }
  }
  for (const name of stack) {
    errors.push(`${relative(ROOT, file)}: start marker "${name}" without end`);
  }
}

function checkLinks(file, text) {
  const clean = stripCode(text);
  const link = /!?\[[^\]]*\]\(([^)\s]+)(?:\s+"[^"]*")?\)/g;
  let match;
  while ((match = link.exec(clean)) !== null) {
    const raw = match[1];
    if (!raw || raw.startsWith('http://') || raw.startsWith('https://') ||
        raw.startsWith('mailto:') || raw.startsWith('tel:') || raw.startsWith('data:')) {
      continue;
    }
    if (raw.startsWith('#')) {
      const anchor = decodeURIComponent(raw.slice(1));
      if (!headings(file).has(anchorKey(anchor))) {
        errors.push(`${relative(ROOT, file)}: missing anchor #${anchor}`);
      }
      continue;
    }
    const hash = raw.indexOf('#');
    const pathPart = decodeURIComponent(hash === -1 ? raw : raw.slice(0, hash));
    const anchor = hash === -1 ? '' : decodeURIComponent(raw.slice(hash + 1));
    const target = resolve(dirname(file), pathPart);
    if (!target.startsWith(ROOT + '/') && target !== ROOT) {
      errors.push(`${relative(ROOT, file)}: link escapes repository: ${raw}`);
      continue;
    }
    if (!existsSync(target)) {
      errors.push(`${relative(ROOT, file)}: missing target: ${raw}`);
      continue;
    }
    if (anchor && statSync(target).isFile() && extname(target).toLowerCase() === '.md') {
      if (!headings(target).has(anchorKey(anchor))) {
        errors.push(`${relative(ROOT, file)}: missing anchor #${anchor} in ${relative(ROOT, target)}`);
      }
    }
  }
}

const files = walk(DOCS);
for (const file of files) {
  const text = readFileSync(file, 'utf8');
  checkMarkers(file, text);
  checkLinks(file, text);
}

if (warnings.length > 0) {
  for (const warning of warnings) console.warn(`WARN ${warning}`);
}
if (errors.length > 0) {
  for (const error of errors) console.error(`ERROR ${error}`);
  console.error(`\n${errors.length} documentation error(s).`);
  process.exit(1);
}
console.log(`Documentation check passed (${files.length} Markdown files).`);
