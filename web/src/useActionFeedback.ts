import { useEffect, useRef, useState } from 'react';
import type { Result } from './types';

export type ActionStatus = 'idle' | 'pending' | 'success' | 'error';

export function useActionFeedback() {
  const [status, setStatus] = useState<ActionStatus>('idle');
  const pending = useRef(false);
  const mounted = useRef(true);
  const timer = useRef<number | undefined>(undefined);
  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; clearTimeout(timer.current); };
  }, []);
  async function run(action: () => Promise<Result>) {
    if (pending.current) return;
    pending.current = true;
    clearTimeout(timer.current);
    setStatus('pending');
    try {
      const result = await action();
      if (mounted.current) {
        setStatus(result.ok ? 'success' : 'error');
        timer.current = window.setTimeout(() => setStatus('idle'), 1000);
      }
      return result;
    } finally {
      pending.current = false;
    }
  }
  return { status, run };
}
