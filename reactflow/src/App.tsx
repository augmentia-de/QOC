import type { CSSProperties } from 'react';
import { Link, NavLink, Navigate, Routes, Route, useLocation } from 'react-router-dom';
import { useIsMobile } from './hooks/useMediaQuery.ts';
import { hitlNavLabel, useHitlTaskCount } from './hooks/useHitlTaskCount.ts';
import { useUiMode, type UiMode } from './uiMode.ts';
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
import FilesPage from './pages/FilesPage.tsx';
import A2APage from './pages/A2APage.tsx';
import LlmTracePage from './pages/LlmTracePage.tsx';
import TeamsPage from './pages/Teams.tsx';
import { isOidcEnabled, loginOrLogout, getToken } from '@shared/auth';
import { useState, useEffect } from 'react';

const WORKFLOW_NAV = new Set(['/workflows', '/editor', '/runs', '/agents', '/testbench']);

interface NavEntry {
  to: string;
  label: string;
  /** Cluster label in the top bar; empty entries render without a label. */
  group?: string;
  /** Expert-only surfaces (raw config, graphs, technical monitoring). */
  expertOnly?: boolean;
  /** Requires the optional team module (`teamsEnabled` from /config.js). */
  teamOnly?: boolean;
}

const NAV: NavEntry[] = [
  { to: '/', label: 'Dashboard' },
  { to: '/chat', label: 'Chat' },
  { to: '/workflows', label: 'Workflows', group: 'Erstellen' },
  { to: '/editor', label: 'Editor', group: 'Erstellen', expertOnly: true },
  { to: '/agents', label: 'Agents', group: 'Erstellen' },
  { to: '/teams', label: 'Teams', group: 'Erstellen', teamOnly: true },
  { to: '/testbench', label: 'Testbench', group: 'Erstellen', expertOnly: true },
  { to: '/runs', label: 'Runs', group: 'Betrieb' },
  { to: '/hitl', label: 'HITL', group: 'Betrieb' },
  { to: '/mcp-servers', label: 'MCP', group: 'Betrieb', expertOnly: true },
  { to: '/a2a', label: 'A2A', group: 'Betrieb', expertOnly: true },
  { to: '/files', label: 'Dateien', group: 'Wissen' },
  { to: '/memory', label: 'Memory', group: 'Wissen' },
  { to: '/llm-trace', label: 'LLM-Trace', group: 'Wissen', expertOnly: true },
  { to: '/settings', label: 'Settings' },
];

function configFlag(name: string, fallback: boolean): boolean {
  if (typeof window === 'undefined') return fallback;
  const value = (window as any).QOC_AUTH?.[name];
  return typeof value === 'boolean' ? value : fallback;
}

function navLinkStyle(active: boolean, highlight: boolean, isMobile: boolean): CSSProperties {
  if (active) {
    return {
      color: '#161616',
      textDecoration: 'none',
      fontSize: isMobile ? 11 : 12,
      padding: isMobile ? '4px 6px' : '4px 8px',
      borderRadius: 4,
      background: '#4f8cff',
      fontWeight: 700,
      whiteSpace: isMobile ? 'nowrap' : 'normal',
    };
  }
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

function GroupLabel({ text }: { text: string }) {
  return <span style={{ fontSize: 10, color: '#777', marginLeft: 6, marginRight: -2, userSelect: 'none' }}>{text}:</span>;
}

function ModeToggle({ mode, setMode }: { mode: UiMode; setMode: (mode: UiMode) => void }) {
  const option = (value: UiMode, label: string): CSSProperties => ({
    padding: '2px 8px',
    fontSize: 11,
    borderRadius: 4,
    border: '1px solid #333',
    cursor: 'pointer',
    background: mode === value ? '#4f8cff' : 'transparent',
    color: mode === value ? '#161616' : '#d4d4d4',
    fontWeight: mode === value ? 700 : 400,
  });
  return (
    <span style={{ display: 'inline-flex', gap: 4, alignItems: 'center' }} title="Experte zeigt JSON, Rohdaten und Debug-Ansichten">
      <span style={{ fontSize: 10, color: '#777' }}>Modus</span>
      <button style={option('simple', 'Einfach')} onClick={() => setMode('simple')}>Einfach</button>
      <button style={option('expert', 'Experte')} onClick={() => setMode('expert')}>Experte</button>
    </span>
  );
}

export default function App() {
  const isMobile = useIsMobile();
  const hitlCount = useHitlTaskCount();
  const { mode, isExpert, setMode } = useUiMode();
  const [authed, setAuthed] = useState<boolean>(!!getToken());
  const [menuOpen, setMenuOpen] = useState(false);
  const location = useLocation();

  const workflowsEnabled = configFlag('workflowsEnabled', true);
  // The mode changes navigation and density only: deep links keep working.
  const generateEnabled = workflowsEnabled
    && (typeof window !== 'undefined' && (window as any).QOC_AUTH?.generateEnabled === true);
  const teamsEnabled = configFlag('teamsEnabled', false);
  const oidc = isOidcEnabled();

  const visibleNav = NAV.filter((entry) => {
    if (entry.teamOnly && !teamsEnabled) return false;
    if (entry.expertOnly && !isExpert) return false;
    if (WORKFLOW_NAV.has(entry.to) && !workflowsEnabled) return false;
    return true;
  });

  useEffect(() => {
    // Deep-link from question notification emails: /?question=... or /chat?question=...
    const params = new URLSearchParams(window.location.search);
    if (params.has('question') && window.location.pathname !== '/chat') {
      window.location.replace('/chat' + window.location.search);
    }
  }, []);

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

  useEffect(() => {
    // Close the mobile menu after every navigation.
    setMenuOpen(false);
  }, [location.pathname]);

  const handleAuth = async () => {
    await loginOrLogout();
    setAuthed(!!getToken());
  };
  const loginBtn = oidc ? (
    <button onClick={handleAuth} style={{ color: '#d4d4d4', fontSize: 12, padding: '4px 8px', borderRadius: 4, background: authed ? '#5cb85c' : '#337ab7', border: 'none', cursor: 'pointer' }}>
      {authed ? 'Logout' : 'Login'}
    </button>
  ) : null;

  const renderNavItems = (mobile: boolean) =>
    visibleNav.map((entry, index) => {
      const showGroup = !mobile && entry.group && visibleNav[index - 1]?.group !== entry.group;
      const highlight = entry.to === '/hitl' && hitlCount > 0;
      return (
        <span key={entry.to} style={{ display: 'inline-flex', alignItems: 'center' }}>
          {showGroup && <GroupLabel text={entry.group!} />}
          <NavLink
            to={entry.to}
            end={entry.to === '/'}
            style={({ isActive }) => navLinkStyle(isActive, highlight, mobile)}
            title={highlight ? `${hitlCount} offene HITL-Tasks` : undefined}
          >
            {entry.to === '/hitl' ? hitlNavLabel(hitlCount) : entry.label}
          </NavLink>
        </span>
      );
    });

  return (
    <div style={{ display: 'flex', flexDirection: 'column', width: '100vw', height: '100vh', background: '#161616', color: '#d4d4d4' }}>
      {!isMobile && (
        <nav style={{ display: 'flex', gap: 8, padding: '8px 16px', background: '#1e1e1e', borderBottom: '1px solid #333', alignItems: 'center', flexWrap: 'wrap' }}>
          <span style={{ fontWeight: 'bold', color: '#5bc0de', marginRight: 8 }}>QOC</span>
          {renderNavItems(false)}
          {generateEnabled && (
            <NavLink to="/generate" style={({ isActive }) => navLinkStyle(isActive, false, false)}>Generate</NavLink>
          )}
          <span style={{ marginLeft: 'auto', display: 'inline-flex', gap: 8, alignItems: 'center' }}>
            <ModeToggle mode={mode} setMode={setMode} />
            {loginBtn}
          </span>
        </nav>
      )}
      {isMobile && (
        <nav style={{ padding: '8px 12px', background: '#1e1e1e', borderBottom: '1px solid #333', display: 'flex', gap: 8, alignItems: 'center' }}>
          <span style={{ fontWeight: 'bold', color: '#5bc0de' }}>QOC</span>
          <button
            onClick={() => setMenuOpen((open) => !open)}
            aria-expanded={menuOpen}
            aria-label="Menü"
            style={{ padding: '4px 10px', background: '#2d2d2d', color: '#d4d4d4', border: '1px solid #555', borderRadius: 4, cursor: 'pointer', fontSize: 12 }}
          >
            ☰ Menü
          </button>
          <span style={{ marginLeft: 'auto', display: 'inline-flex', gap: 6, alignItems: 'center' }}>
            <ModeToggle mode={mode} setMode={setMode} />
            {loginBtn}
          </span>
          {menuOpen && (
            <div style={{ position: 'absolute', top: 44, left: 0, right: 0, background: '#1e1e1e', borderBottom: '1px solid #333', padding: '8px 12px', display: 'flex', flexDirection: 'column', gap: 6, zIndex: 90 }}>
              {renderNavItems(true)}
              {generateEnabled && (
                <NavLink to="/generate" style={({ isActive }) => navLinkStyle(isActive, false, true)}>Generate</NavLink>
              )}
            </div>
          )}
        </nav>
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
          {teamsEnabled && <Route path="/teams" element={<TeamsPage />} />}
          <Route path="/mcp-servers" element={<McpServers />} />
          <Route path="/a2a" element={<A2APage />} />
          <Route path="/files" element={<FilesPage />} />
          <Route path="/memory" element={<Memory />} />
          <Route path="/llm-trace" element={<LlmTracePage />} />
          {generateEnabled && <Route path="/generate" element={<Generate />} />}
          {workflowsEnabled && <Route path="/testbench" element={<Testbench />} />}
          <Route path="/hitl" element={<HITL />} />
          <Route path="/settings" element={<Settings />} />
          <Route path="*" element={<Navigate to="/chat" replace />} />
        </Routes>
      </div>
    </div>
  );
}
