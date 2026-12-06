import { useState } from 'react';
import type { Scene, Send } from '../types';
import { t } from '../strings';
import { ActionButton } from './ActionButton';
import { useActionFeedback } from '../useActionFeedback';

function SceneRow({ scene, send, index }: { scene: Scene; send: Send; index: number }) {
  const [editing, setEditing] = useState(false);
  const apply = useActionFeedback();
  return <li className="scene-row"><span className="scene-index" aria-hidden="true">{String(index + 1).padStart(2, '0')}</span><div className="scene-description">{editing ? <form className="rename-form" onSubmit={async e => { e.preventDefault(); const r = await send('scene.rename', { id: scene.id, name: new FormData(e.currentTarget).get('name') }); if (r.ok) setEditing(false); }}><input name="name" aria-label={t.sceneName} defaultValue={scene.name} required maxLength={64} autoFocus /><button>{t.rename}</button></form> : <strong>{scene.name}</strong>}<small>{scene.fixtures} {t.fixturesUnit} · {new Date(scene.savedAt).toLocaleString('zh-CN', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' })}</small></div>
    <div className="inline-actions"><ActionButton className="cue-button" status={apply.status} aria-label={`${t.applyScene} ${scene.name}`} onClick={() => void apply.run(() => send('scene.apply', { id: scene.id }))}>{t.applyScene}</ActionButton><button className="quiet" onClick={() => setEditing(!editing)}>{t.rename}</button><button className="quiet danger-text" aria-label={`${t.delete} ${scene.name}`} onClick={() => { if (confirm(t.deleteConfirm)) void send('scene.delete', { id: scene.id }); }}>{t.delete}</button></div>
  </li>;
}
export function ScenePanel({ scenes, send, disabled }: { scenes: Scene[]; send: Send; disabled: boolean }) {
  const [name, setName] = useState('');
  const save = useActionFeedback();
  return <section className="scene-panel"><h2>{t.scenes}<span className="count">{scenes.length}</span></h2><p className="hint">{t.sceneHelp}</p>
    <fieldset disabled={disabled}><form className="scene-form" onSubmit={async e => { e.preventDefault(); const r = await save.run(() => send('scene.save', { name })); if (r?.ok) setName(''); }}><label><span>{t.sceneName}</span><input placeholder={t.sceneName} value={name} onChange={e => setName(e.target.value)} maxLength={64} required /></label><ActionButton status={save.status} disabled={!name.trim()}>{t.saveScene}</ActionButton></form>
    {scenes.length ? <ul className="scene-list">{scenes.map((scene, index) => <SceneRow key={scene.id} scene={scene} index={index} send={send} />)}</ul> : <p className="subtle-empty">{t.noScenes}</p>}
    </fieldset>
  </section>;
}
