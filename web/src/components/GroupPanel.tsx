import { useEffect, useState } from 'react';
import type { Fixture, Group, Send } from '../types';
import { t } from '../strings';
import { ActionButton } from './ActionButton';
import { useActionFeedback } from '../useActionFeedback';

export function GroupPanel({ groups, fixtures, ids, select, send, disabled }: {
  groups: Group[]; fixtures: Fixture[]; ids: string[]; select: (ids: string[]) => void; send: Send; disabled: boolean;
}) {
  const [editing, setEditing] = useState<string>();
  const [name, setName] = useState('');
  const save = useActionFeedback();
  useEffect(() => {
    if (editing && !groups.some(group => group.id === editing)) {
      setEditing(undefined);
      setName('');
    }
  }, [groups, editing]);
  function move(index: number, offset: number) {
    const next = [...ids]; [next[index], next[index + offset]] = [next[index + offset], next[index]]; select(next);
  }
  return <aside className="group-panel"><h2>{t.groups}</h2>
    <nav aria-label={t.groups} className="group-nav">
      <button onClick={() => { select(fixtures.map(f => f.id)); setEditing(undefined); setName(''); }}>{t.all}<span>{fixtures.length}</span></button>
      {groups.map(g => <button key={g.id} aria-pressed={editing === g.id && g.fixtures.join() === ids.join()} className={editing === g.id && g.fixtures.join() === ids.join() ? 'active' : ''} onClick={() => { setEditing(g.id); setName(g.name); select(g.fixtures); }}><span className="truncate">{g.name}</span><span>{g.fixtures.length}</span></button>)}
      {!groups.length && <p className="hint">{t.noGroups}</p>}
    </nav>
    <fieldset disabled={disabled}><form className="group-form" onSubmit={async e => {
      e.preventDefault(); const result = await save.run(() => send('group.save', { ...(editing ? { id: editing } : {}), name, ids }));
      if (result?.ok && !editing) setName('');
    }}>
      <label htmlFor="group-name">{t.groupName}</label><input id="group-name" value={name} onChange={e => setName(e.target.value)} required maxLength={64} />
      <ActionButton type="submit" status={save.status} disabled={!ids.length || !name.trim()}>{t.saveGroup}</ActionButton>
      {editing && <div className="inline-actions"><button type="button" onClick={() => { setEditing(undefined); setName(''); }}>{t.newGroup}</button><button type="button" className="danger-text" onClick={async () => { if (confirm(t.deleteConfirm)) { const r = await send('group.delete', { id: editing }); if (r.ok) { setEditing(undefined); setName(''); } } }}>{t.deleteGroup}</button></div>}
    </form></fieldset><p className="hint">{t.groupHelp}</p>
    {ids.length > 0 && <details className="member-order"><summary>{t.members} ({ids.length})</summary><ol>{ids.map((id, i) => <li key={id}><span className="truncate">{fixtures.find(f => f.id === id)?.name || id.slice(0, 8)}</span><div><button aria-label={`${t.moveUp} ${i + 1}`} disabled={i === 0} onClick={() => move(i, -1)}><svg viewBox="0 0 16 16" aria-hidden="true"><path d="m4 10 4-4 4 4" /></svg></button><button aria-label={`${t.moveDown} ${i + 1}`} disabled={i === ids.length - 1} onClick={() => move(i, 1)}><svg viewBox="0 0 16 16" aria-hidden="true"><path d="m4 6 4 4 4-4" /></svg></button><button aria-label={`${t.removeMember} ${i + 1}`} onClick={() => select(ids.filter(v => v !== id))}><svg viewBox="0 0 16 16" aria-hidden="true"><path d="m5 5 6 6m0-6-6 6" /></svg></button></div></li>)}</ol></details>}
  </aside>;
}
