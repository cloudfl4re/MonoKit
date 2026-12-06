import { useCallback, useState } from 'react';
import type { ConsoleApi, Send } from '../types';
import { DemoModel } from './DemoModel';
import { t } from '../strings';

export function useDemoConsole(): ConsoleApi {
  const [model] = useState(() => new DemoModel());
  const [snapshot, setSnapshot] = useState(model.snapshot);
  const [notice, setNotice] = useState<ConsoleApi['notice']>();
  const send: Send = useCallback(async (op, data) => {
    const ok = model.apply(op, data);
    setSnapshot(model.snapshot);
    const message = ok ? t.demoUpdated : t.demoFailed;
    setNotice({ message, error: !ok });
    return { type: 'result', requestId: String(model.snapshot.revision), ok, message };
  }, [model]);
  return { status: 'ready', snapshot, notice, send, connect: () => {}, disconnect: () => {}, dismiss: () => setNotice(undefined) };
}
