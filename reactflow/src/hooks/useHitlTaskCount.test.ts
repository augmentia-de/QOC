import { describe, expect, it } from 'vitest';
import { hitlNavLabel, hitlTaskCount } from './useHitlTaskCount';

describe('hitlTaskCount', () => {
  it('counts tasks in a valid response', () => {
    expect(hitlTaskCount({ tasks: [{ runId: 'a' }, { runId: 'b' }] })).toBe(2);
  });

  it('returns zero for an empty or malformed response', () => {
    expect(hitlTaskCount({ tasks: [] })).toBe(0);
    expect(hitlTaskCount({})).toBe(0);
    expect(hitlTaskCount(null)).toBe(0);
    expect(hitlTaskCount('tasks')).toBe(0);
  });
});

describe('hitlNavLabel', () => {
  it('stays plain without open tasks', () => {
    expect(hitlNavLabel(0)).toBe('HITL');
  });

  it('shows the open count and caps it at 99+', () => {
    expect(hitlNavLabel(3)).toBe('HITL (3)');
    expect(hitlNavLabel(100)).toBe('HITL (99+)');
  });
});
