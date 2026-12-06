import type { ButtonHTMLAttributes } from 'react';
import type { ActionStatus } from '../useActionFeedback';
import { t } from '../strings';

export function ActionButton({ status, children, className = '', disabled, ...props }: ButtonHTMLAttributes<HTMLButtonElement> & { status: ActionStatus }) {
  const message = status === 'pending' ? t.sending : status === 'success' ? t.confirmed : t.actionFailed;
  return <button {...props} className={`action-button ${className}`} data-status={status} disabled={disabled || status === 'pending'} aria-busy={status === 'pending'}>
    <span className="action-label" aria-hidden={status !== 'idle'}>{children}</span>
    <span className="action-feedback" aria-hidden={status === 'idle'}>
      {status === 'success' && <svg viewBox="0 0 16 16" aria-hidden="true"><path d="m3 8 3 3 7-7" /></svg>}
      {message}
    </span>
  </button>;
}
