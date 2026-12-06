import type { CSSProperties } from 'react';
import { Link, Navigate, Routes, Route } from 'react-router-dom';
import { useIsMobile } from './hooks/useMediaQuery.ts';
import { hitlNavLabel, useHitlTaskCount } from './hooks/useHitlTaskCount.ts';
import EditorPage from './EditorPage.tsx';
import ChatPage from './features/chat/ChatPage.tsx';
import Dashboard from './pages/Dashboard.tsx';
import Workflows from './pages/Workflows.tsx';
import Agents from './pages/Agents.tsx';
import McpServers from './pages/McpServers.tsx';
import Generate from './pages/Generate.tsx';
import Runs from './pages/Runs.tsx';
import HITL from './pages/HITL.tsx';
import Testbench from './pages/Testbench.tsx';
import Settings from './pages/Settings.tsx';
import Memory from './pages/Memory.tsx';
import { isOidcEnabled, loginOrLogout, getToken } from '@shared/auth';
import { useState, useEffect } from 'react';

const WORKFLOW_NAV = new Set(['/workflows', '/editor', '/runs', '/agents', '/testbench']);

const NAV = [
  { to: '/', label: 'Dashboard' },
  { to: '/chat', label: 'Chat' },
  { to: '/workflows', label: 'Workflows' },
  { to: '/editor', label: 'Editor' },
  { to: '/runs', label: 'Runs' },
  { to: '/agents', label: 'Agents' },
  { to: '/mcp-servers', label: 'MCP Servers' },
  { to: '/testbench', label: 'Testbench' },
  { to: '/hitl', label: 'HITL' },
  { to: '/memory', label: 'Memory' },
  { to: '/settings', label: 'Settings' },
];

function Stub({ title }: { title: string }) {
  return (
    <div style={{ padding: 24, color: '#d4d4d4' }}>
      <h2 style={{ color: '#5bc0de' }}>{title}</h2>
      <p style={{ color: '#999' }}>Coming soon.</p>
    </div>
  );
}

function navLinkStyle(highlight: boolean, isMobile: boolean): CSSProperties {
  return {
    color: highlight ? '#161616' : '#d4d4d4',
    textDecoration: 'none',
    fontSize: isMobile ? 11 : 12,
    padding: isMobile ? '4px 6px' : '4px 8px',
    borderRadius: 4,
    background: highlight ? '#f0ad4e' : '#2d2d2d',
    fontWeight: highlight ? 700 : 400,
    whiteSpace: isMobile ? 'nowrap' : 'normal',
  };
}

export default function App() {
  const isMobile = useIsMobile();
  const hitlCount = useHitlTaskCount();
  const [authed, setAuthed] = useState<boolean>(!!getToken());

  useEffect(() => {
    // Deep-link from question notification emails: /?question=... or /chat?question=...
    const params = new URLSearchParams(window.location.search);
    if (params.has('question') && window.location.pathname !== '/chat') {
      window.location.replace('/chat' + window.location.search);
    }
  }, []);
  const workflowsEnabled = (typeof window === 'undefined' || (window as any).QOC_AUTH?.workflowsEnabled !== false);
  const generateEnabled = workflowsEnabled
    && (typeof window !== 'undefined' && (window as any).QOC_AUTH?.generateEnabled === true);
  const oidc = isOidcEnabled();
  const nav = workflowsEnabled ? NAV : NAV.filter((n) => !WORKFLOW_NAV.has(n.to));
  useEffect(() => {
    // handle OIDC callback if present
    (async () => {
      const { handleOidcCallback } = await import('@shared/auth');
      const handled = await handleOidcCallback();
      if (handled) {
        // Reload so every view mounts with the freshly stored token instead of
        // rendering one cycle with the pre-login (401) API results.
        window.location.replace(window.location.pathname);
        return;
      }
      setAuthed(!!getToken());
    })();
  }, []);
  const handleAuth = async () => {
    await loginOrLogout();
    setAuthed(!!getToken());
  };
  const loginBtn = oidc ? (
    <button onClick={handleAuth} style={{ color: '#d4d4d4', fontSize: 12, padding: '4px 8px', borderRadius: 4, background: authed ? '#5cb85c' : '#337ab7', border: 'none', cursor: 'pointer' }}>
      {authed ? 'Logout' : 'Login'}
    </button>
  ) : null;
  return (
    <div style={{ display: 'flex', flexDirection: 'column', width: '100vw', height: '100vh', background: '#161616', color: '#d4d4d4' }}>
      {!isMobile && (
        <nav style={{ display: 'flex', gap: 12, padding: '8px 16px', background: '#1e1e1e', borderBottom: '1px solid #333', alignItems: 'center', flexWrap: 'wrap' }}>
          <span style={{ fontWeight: 'bold', color: '#5bc0de', marginRight: 8 }}>QOC</span>
          {nav.map((n) => {
            const highlight = n.to === '/hitl' && hitlCount > 0;
            return (
              <Link
                key={n.to}
                to={n.to}
                style={navLinkStyle(highlight, false)}
                title={highlight ? `${hitlCount} offene HITL-Tasks` : undefined}
              >
                {n.to === '/hitl' ? hitlNavLabel(hitlCount) : n.label}
              </Link>
            );
          })}
          {generateEnabled && (
            <Link to="/generate" style={{ color: '#d4d4d4', textDecoration: 'none', fontSize: 12, padding: '4px 8px', borderRadius: 4, background: '#2d2d2d' }}>Generate</Link>
          )}
          {loginBtn && <span style={{ marginLeft: 'auto' }}>{loginBtn}</span>}
        </nav>
      )}
      {isMobile && (
        <div style={{ padding: '8px 12px', background: '#1e1e1e', borderBottom: '1px solid #333', display: 'flex', gap: 8, overflowX: 'auto', alignItems: 'center' }}>
          {nav.map((n) => {
            const highlight = n.to === '/hitl' && hitlCount > 0;
            return (
              <Link
                key={n.to}
                to={n.to}
                style={navLinkStyle(highlight, true)}
                title={highlight ? `${hitlCount} offene HITL-Tasks` : undefined}
              >
                {n.to === '/hitl' ? hitlNavLabel(hitlCount) : n.label}
              </Link>
            );
          })}
          {generateEnabled && (
            <Link to="/generate" style={{ color: '#d4d4d4', textDecoration: 'none', fontSize: 11, padding: '4px 6px', borderRadius: 4, background: '#2d2d2d', whiteSpace: 'nowrap' }}>Generate</Link>
          )}
          {loginBtn}
        </div>
      )}
      <div style={{ flex: 1, minHeight: 0, overflow: 'auto' }}>
        <Routes>
          <Route path="/" element={<Dashboard />} />
          <Route path="/chat" element={<ChatPage />} />
          {workflowsEnabled && <Route path="/workflows" element={<Workflows />} />}
          {workflowsEnabled && <Route path="/workflows/:id" element={<EditorPage />} />}
          {workflowsEnabled && <Route path="/editor" element={<EditorPage />} />}
          {workflowsEnabled && <Route path="/runs" element={<Runs />} />}
          {workflowsEnabled && <Route path="/agents" element={<Agents />} />}
          <Route path="/mcp-servers" element={<McpServers />} />
          {generateEnabled && <Route path="/generate" element={<Generate />} />}
          {workflowsEnabled && <Route path="/testbench" element={<Testbench />} />}
          <Route path="/hitl" element={<HITL />} />
          <Route path="/memory" element={<Memory />} />
          <Route path="/settings" element={<Settings />} />
          <Route path="*" element={<Navigate to="/chat" replace />} />
        </Routes>
      </div>
    </div>
  );
}
