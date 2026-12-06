import { useCallback, useEffect, useRef, useState } from 'react';
import { t } from './strings';
import type { Result, Send, Snapshot } from './types';

export function useConsole() {
  const [status, setStatus] = useState<'idle' | 'connecting' | 'ready' | 'closed'>('idle');
  const [snapshot, setSnapshot] = useState<Snapshot>();
  const [notice, setNotice] = useState<{ message: string; error: boolean }>();
  const socket = useRef<WebSocket | undefined>(undefined);
  const requestSequence = useRef(0);
  const pending = useRef(new Map<string, { resolve: (r: Result) => void; timer: number }>());
  const notify = useCallback((message: string, error = false) => setNotice({ message, error }), []);
  const finishPending = useCallback(() => {
    pending.current.forEach(({ resolve, timer }, requestId) => {
      clearTimeout(timer);
      resolve({ type: 'result', requestId, ok: false, message: t.connectionLost });
    });
    pending.current.clear();
  }, []);
  const connect = useCallback((token: string) => {
    socket.current?.close();
    finishPending();
    setStatus('connecting');
    setNotice(undefined);
    const ws = new WebSocket(`${location.protocol === 'https:' ? 'wss:' : 'ws:'}//${location.host}/ws`);
    let connectionError = false;
    socket.current = ws;
    ws.onopen = () => ws.send(JSON.stringify({ op: 'auth', token }));
    ws.onmessage = event => {
      if (socket.current !== ws) return;
      const message = JSON.parse(event.data);
      if (message.type === 'authenticated') setStatus('ready');
      if (message.type === 'state') setSnapshot(message);
      if (message.type === 'result') {
        const request = pending.current.get(message.requestId);
        if (request) {
          clearTimeout(request.timer);
          pending.current.delete(message.requestId);
          request.resolve(message);
          notify(message.message || t.saved, !message.ok);
        }
      }
    };
    ws.onclose = event => {
      if (socket.current !== ws) return;
      setStatus('closed');
      finishPending();
      notify(event.reason === 'auth_failed' ? t.authFailed : connectionError ? t.connectionFailed : t.connectionLost, true);
    };
    ws.onerror = () => { connectionError = true; };
  }, [finishPending, notify]);
  const send: Send = useCallback((op, data) => {
    const ws = socket.current;
    if (!ws || ws.readyState !== WebSocket.OPEN || status !== 'ready') {
      return Promise.resolve({ type: 'result', requestId: '', ok: false, message: t.connectionLost });
    }
    const requestId = String(++requestSequence.current);
    return new Promise(resolve => {
      const timer = window.setTimeout(() => {
        pending.current.delete(requestId);
        notify(t.timeout, true);
        resolve({ type: 'result', requestId, ok: false, message: t.timeout });
      }, 5000);
      pending.current.set(requestId, { resolve, timer });
      ws.send(JSON.stringify({ version: 1, requestId, op, data }));
    });
  }, [status, notify]);
  const disconnect = useCallback(() => socket.current?.close(), []);
  useEffect(() => () => { socket.current?.close(); finishPending(); }, [finishPending]);
  return { status, snapshot, notice, connect, disconnect, send, dismiss: () => setNotice(undefined) };
}
