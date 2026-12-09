import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { QocApi } from '../services/qocApi.ts';
import WorkspaceSwitcher from '../components/WorkspaceSwitcher';
import { useUiMode } from '../uiMode';

const card = { background: '#1e1e1e', borderRadius: 6, border: '1px solid #333', padding: 16, marginBottom: 20 } as const;
const inp = { width: '100%', padding: '6px 10px', background: '#1e1e1e', color: '#d4d4d4', border: '1px solid #555', borderRadius: 4, fontSize: 13 };
const btn = (bg: string, disabled = false) => ({
  padding: '6px 14px', background: disabled ? '#333' : bg, color: disabled ? '#777' : '#fff',
  border: 'none', borderRadius: 4, cursor: disabled ? 'not-allowed' : 'pointer', fontSize: 13,
});

/**
 * Settings hold only controls that actually do something. The backend URL is
 * fixed by the deployment, the theme has no CSS behind it, and MCP servers
 * have their own page — none of them belong here as decoration.
 */
export default function Settings() {
  const { mode, setMode } = useUiMode();
  const [reloadingConfig, setReloadingConfig] = useState(false);
  const [configMessage, setConfigMessage] = useState('');

  useEffect(() => {
    if (configMessage) {
      const timer = window.setTimeout(() => setConfigMessage(''), 4000);
      return () => window.clearTimeout(timer);
    }
  }, [configMessage]);

  const reloadConfig = async () => {
    setReloadingConfig(true);
    setConfigMessage('');
    try {
      await QocApi.config.reload();
      setConfigMessage('Konfiguration neu geladen.');
    } catch (e) {
      console.error(e);
      setConfigMessage('Neuladen fehlgeschlagen: ' + (e instanceof Error ? e.message : String(e)));
    } finally {
      setReloadingConfig(false);
    }
  };

  return (
    <div style={{ padding: 24, color: '#d4d4d4', maxWidth: 760 }}>
      <h1 style={{ fontSize: 22, color: '#5bc0de', marginBottom: 16 }}>Settings</h1>

      <div style={{ ...card, maxWidth: 480 }}>
        <h2 style={{ fontSize: 14, color: '#5bc0de', marginBottom: 10 }}>Oberfläche</h2>
        <label style={{ display: 'block', fontSize: 11, color: '#999', marginBottom: 2 }}>UI-Modus</label>
        <select value={mode} onChange={(e) => setMode(e.target.value as typeof mode)} style={inp}>
          <option value="simple">Einfach — Aufgaben, Ergebnisse, keine Rohdaten</option>
          <option value="expert">Experte — inklusive JSON, Rohdaten und Debug-Ansichten</option>
        </select>
        <p style={{ fontSize: 11, color: '#777', marginTop: 8, marginBottom: 0 }}>
          Der Modus ändert nur die Ansicht, nie die Rechte. Editor, Testbench, MCP, A2A und LLM-Trace
          erscheinen nur im Experten-Modus in der Navigation.
        </p>
      </div>

      <div style={{ ...card, maxWidth: 480 }}>
        <h2 style={{ fontSize: 14, color: '#5bc0de', marginBottom: 10 }}>Engine-Konfiguration</h2>
        <p style={{ fontSize: 12, color: '#999', marginTop: 0 }}>
          Lädt Agents, Skills und Workflows neu, ohne die laufenden Sessions zu unterbrechen.
        </p>
        <button onClick={() => void reloadConfig()} disabled={reloadingConfig} style={btn('#f0ad4e', reloadingConfig)}>
          {reloadingConfig ? 'Lädt…' : 'Konfiguration neu laden'}
        </button>
        {configMessage ? <span style={{ marginLeft: 10, fontSize: 12, color: '#5cb85c' }}>{configMessage}</span> : null}
      </div>

      <div style={card}>
        <h2 style={{ fontSize: 14, color: '#5bc0de', marginBottom: 10 }}>Workspace</h2>
        <p style={{ fontSize: 12, color: '#999', marginTop: 0, marginBottom: 8 }}>
          Projekt-Root für Agenten, Dateien und Shell. Der Pfad muss innerhalb der erlaubten Basis liegen.
        </p>
        <WorkspaceSwitcher bordered={false} />
      </div>

      <div style={{ ...card, maxWidth: 480 }}>
        <h2 style={{ fontSize: 14, color: '#5bc0de', marginBottom: 10 }}>MCP-Server</h2>
        <p style={{ fontSize: 12, color: '#999', marginTop: 0, marginBottom: 8 }}>
          Server hinzufügen, Tools einsehen und Verbindungen neu laden — gesammelt auf einer Seite.
        </p>
        <Link to="/mcp-servers" style={{ color: '#4f8cff', fontSize: 13, textDecoration: 'none' }}>MCP-Server verwalten →</Link>
      </div>
    </div>
  );
}
