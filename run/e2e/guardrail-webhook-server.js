// Mini guardrail webhook server for E2E testing.
// Runs on port 8092 by default.
// Endpoints:
//   POST /guardrail/pii-redaction  - blocks input containing PII patterns
//   POST /guardrail/secret-scan     - blocks output containing secrets
//   GET  /health                   - health check
//
// Usage: node tests/guardrail-webhook-server.js

const http = require('http');
const PORT = process.env.GUARDRAIL_PORT || 8092;

const PII_PATTERNS = [
  /\b\d{3}-\d{2}-\d{4}\b/,          // SSN
  /\b[\w.+-]+@[\w-]+\.[\w.]+\b/,     // Email
  /\b\d{4}[\s-]?\d{4}[\s-]?\d{4}[\s-]?\d{4}\b/  // Credit card
];

const SECRET_PATTERNS = [
  /sk-[a-zA-Z0-9]{20,}/,             // OpenAI API key
  /password\s*[:=]\s*\S+/i,          // Password assignment
  /secret\s*[:=]\s*\S+/i            // Secret assignment
];

function checkPii(text) {
  for (const pattern of PII_PATTERNS) {
    if (pattern.test(text)) {
      return { blocked: true, reason: 'PII detected: ' + pattern.source };
    }
  }
  return { blocked: false };
}

function checkSecrets(text) {
  for (const pattern of SECRET_PATTERNS) {
    if (pattern.test(text)) {
      return { blocked: true, reason: 'Secret detected: ' + pattern.source };
    }
  }
  return { blocked: false };
}

const server = http.createServer((req, res) => {
  res.setHeader('Content-Type', 'application/json');

  if (req.method === 'GET' && req.url === '/health') {
    res.writeHead(200);
    res.end(JSON.stringify({ status: 'ok', port: PORT }));
    return;
  }

  if (req.method === 'POST') {
    let body = '';
    req.on('data', chunk => { body += chunk; });
    req.on('end', () => {
      let parsed;
      try { parsed = JSON.parse(body); } catch { parsed = { text: body }; }
      const text = parsed.text || parsed.content || parsed.input || body;

      if (req.url.includes('pii-redaction')) {
        const result = checkPii(text);
        if (result.blocked) {
          res.writeHead(403);
          res.end(JSON.stringify({ blocked: true, reason: result.reason, guardrail: 'pii-redaction' }));
        } else {
          res.writeHead(200);
          res.end(JSON.stringify({ blocked: false, text, guardrail: 'pii-redaction' }));
        }
      } else if (req.url.includes('secret-scan')) {
        const result = checkSecrets(text);
        if (result.blocked) {
          res.writeHead(403);
          res.end(JSON.stringify({ blocked: true, reason: result.reason, guardrail: 'secret-scan' }));
        } else {
          res.writeHead(200);
          res.end(JSON.stringify({ blocked: false, text, guardrail: 'secret-scan' }));
        }
      } else {
        res.writeHead(200);
        res.end(JSON.stringify({ blocked: false, text, guardrail: 'unknown' }));
      }
    });
    return;
  }

  res.writeHead(404);
  res.end(JSON.stringify({ error: 'not found' }));
});

server.listen(PORT, () => {
  console.log(`Guardrail webhook server listening on port ${PORT}`);
  console.log(`  Health: http://localhost:${PORT}/health`);
  console.log(`  PII:    http://localhost:${PORT}/guardrail/pii-redaction`);
  console.log(`  Secrets: http://localhost:${PORT}/guardrail/secret-scan`);
});
