import { useEffect, useState } from 'react';
import { apiFetch } from '@shared/auth';

export const HITL_TASKS_CHANGED_EVENT = 'qoc:hitl-tasks-changed';

const POLL_INTERVAL_MS = 5000;
const TASK_LIMIT = 100;

/** Counts the tasks in the `/api/hitl/tasks` response. Malformed payloads mean "no task". */
export function hitlTaskCount(payload: unknown): number {
  if (!payload || typeof payload !== 'object') return 0;
  const tasks = (payload as { tasks?: unknown }).tasks;
  return Array.isArray(tasks) ? tasks.length : 0;
}

/** Nav label with the open-task count, capped at the API limit. */
export function hitlNavLabel(count: number): string {
  return count <= 0 ? 'HITL' : `HITL (${count > 99 ? '99+' : count})`;
}

async function fetchHitlTaskCount(signal: AbortSignal): Promise<number> {
  const user = localStorage.getItem('qoc-user') || 'dev';
  const res = await apiFetch(`/api/hitl/tasks?limit=${TASK_LIMIT}`, {
    headers: { 'X-QOC-User': user },
    signal,
  });
  if (!res.ok) throw new Error(`HITL tasks request failed: HTTP ${res.status}`);
  const payload: unknown = await res.json();
  return hitlTaskCount(payload);
}

/**
 * Number of open workflow HITL tasks. App-owned so the nav stays highlighted
 * on every page, with an immediate refresh after a decision.
 */
export function useHitlTaskCount(): number {
  const [count, setCount] = useState(0);

  useEffect(() => {
    let disposed = false;
    let inFlight: AbortController | null = null;
    let refreshAfterCurrent = false;

    const refresh = async (): Promise<void> => {
      const controller = new AbortController();
      inFlight = controller;
      try {
        const next = await fetchHitlTaskCount(controller.signal);
        if (!disposed) setCount(next);
      } catch (error) {
        const aborted = error instanceof Error && error.name === 'AbortError';
        if (!disposed && !aborted) console.warn('[qoc] HITL-Tasks nicht lesbar:', error);
      } finally {
        if (inFlight === controller) {
          inFlight = null;
          if (refreshAfterCurrent && !disposed) {
            refreshAfterCurrent = false;
            void refresh();
          }
        }
      }
    };

    const requestRefresh = () => {
      if (inFlight) {
        refreshAfterCurrent = true;
        return;
      }
      void refresh();
    };

    const onVisibleOrChanged = () => {
      if (document.visibilityState === 'visible') requestRefresh();
    };
    const poll = () => {
      if (document.visibilityState === 'visible' && !inFlight) void refresh();
    };

    requestRefresh();
    const timer = window.setInterval(poll, POLL_INTERVAL_MS);
    document.addEventListener('visibilitychange', onVisibleOrChanged);
    window.addEventListener(HITL_TASKS_CHANGED_EVENT, onVisibleOrChanged);

    return () => {
      disposed = true;
      inFlight?.abort();
      window.clearInterval(timer);
      document.removeEventListener('visibilitychange', onVisibleOrChanged);
      window.removeEventListener(HITL_TASKS_CHANGED_EVENT, onVisibleOrChanged);
    };
  }, []);

  return count;
}
