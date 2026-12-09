/**
 * Shared Playwright import for the API-level E2E suite.
 *
 * Prefers a locally installed `@playwright/test` (for example from
 * `reactflow/node_modules`) and avoids a machine-specific absolute path.
 */
let playwright;
try {
  playwright = require('@playwright/test');
} catch (error) {
  playwright = require('../reactflow/node_modules/@playwright/test');
}

module.exports = playwright;
