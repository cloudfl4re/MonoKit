import { useEffect, useId, useRef } from 'react';
import type { Fixture, Patch, Send } from '../types';
import { t } from '../strings';
import { RangeField } from './RangeField';
import { ColorField } from './ColorField';
import { SwitchField } from './SwitchField';
import { ActionButton } from './ActionButton';
import { useActionFeedback } from '../useActionFeedback';

export function Inspector({ fixtures, ids, send, disabled }: { fixtures: Fixture[]; ids: string[]; send: Send; disabled: boolean }) {
  const first = fixtures.find(f => f.id === ids[0]);
  const effectId = useId();
  const rename = useActionFeedback();
  const queue = useRef<{ ids: string[]; patch: Patch } | undefined>(undefined);
  const timer = useRef<number | undefined>(undefined);
  const sendRef = useRef(send);
  sendRef.current = send;
  const flush = () => {
    if (queue.current) void sendRef.current('fixture.patch', queue.current);
    queue.current = undefined;
    timer.current = undefined;
  };
  const patch = (change: Patch) => {
    if (queue.current && queue.current.ids.join() !== ids.join()) {
      clearTimeout(timer.current);
      flush();
    }
    const previous = queue.current?.patch || {};
    queue.current = { ids: [...ids], patch: { ...previous, ...change,
      ...(previous.effect || change.effect ? { effect: { ...previous.effect, ...change.effect } } : {}) } };
    if (timer.current === undefined) timer.current = window.setTimeout(flush, 75);
  };
  useEffect(() => () => { clearTimeout(timer.current); }, []);
  if (!first) return <aside className="inspector"><h2>{t.inspector}</h2><div className="empty small"><h3>{t.noSelection}</h3><p>{t.noSelectionHelp}</p></div></aside>;
  const s = first.state;
  return <aside className="inspector"><div className="section-heading"><h2>{t.inspector}</h2><span className="count">{ids.length} {t.fixturesUnit}</span></div>
    <div key={`context:${first.id}`} className="selection-context"><span className="swatch" style={{ backgroundColor: `#${first.state.color.toString(16).padStart(6, '0')}` }} /><span>{t.kinds[first.kind]}<small>{ids.length > 1 ? `${t.selectionReference} · ${first.name}` : `${first.x}, ${first.y}, ${first.z}`}</small></span></div>
    <fieldset key={`controls:${first.id}`} disabled={disabled}>
      {ids.length === 1 ? <form key={`${first.id}:${first.name}`} className="rename-form" onSubmit={e => {
        e.preventDefault(); const form = new FormData(e.currentTarget);
        void rename.run(() => send('fixture.rename', { id: first.id, name: form.get('name') }));
      }}><label className="sr-only" htmlFor="fixture-name">{t.name}</label><input id="fixture-name" name="name" defaultValue={first.name} required maxLength={64} /><ActionButton type="submit" status={rename.status}>{t.rename}</ActionButton></form> : <p className="hint">{t.multiHelp}</p>}
      <section className="control-section"><h3>{t.lightOutput}</h3>
        <SwitchField label={t.enabled} checked={s.enabled} onChange={enabled => patch({ enabled })} />
        <ColorField value={s.color} onChange={color => patch({ color })} />
        <RangeField label={t.intensity} value={s.intensity * 100} min={0} max={100} unit="%" onChange={v => patch({ intensity: v / 100 })} />
      </section>
      <section className="control-section"><h3>{t.beam}</h3>
        <RangeField label={t.angle} value={s.angle} min={0.1} max={90} step={0.1} unit="°" onChange={v => patch({ angle: v })} />
        <RangeField label={t.length} value={s.length} min={1} max={64} unit={t.blocks} onChange={v => patch({ length: v })} />
      </section>
      <section className="control-section"><h3>{t.orientation}</h3>
        <RangeField label={t.pan} value={s.pan} min={-180} max={180} unit="°" onChange={v => patch({ pan: v })} />
        <RangeField label={t.tilt} value={s.tilt} min={-90} max={90} unit="°" onChange={v => patch({ tilt: v })} />
        <p className="hint">{t.orientationHelp}</p>
      </section>
      <section className="control-section"><h3>{t.effects}</h3>
        <div className="effect-options" role="radiogroup" aria-label={t.brightness}>{Object.entries(t.brightnessModes).map(([value, label]) => <label key={value}><input type="radio" name={effectId} value={value} checked={s.effect.brightness === value} onChange={() => patch({ effect: { brightness: value as typeof s.effect.brightness } })} /><span>{label}</span></label>)}</div>
        <RangeField label={t.period} value={s.effect.period} min={0.2} max={60} step={0.1} unit={t.seconds} onChange={v => patch({ effect: { period: v } })} />
        {s.effect.brightness === 'strobe' && <RangeField label={t.frequency} value={s.effect.frequency} min={0.1} max={20} step={0.1} unit="Hz" onChange={v => patch({ effect: { frequency: v } })} />}
        <SwitchField label={t.rainbow} checked={s.effect.rainbow} onChange={rainbow => patch({ effect: { rainbow } })} />
        <SwitchField label={t.swing} checked={s.effect.swing} onChange={swing => patch({ effect: { swing } })} />
        {s.effect.swing && <><RangeField label={t.panAmplitude} value={s.effect.panAmplitude} min={0} max={180} unit="°" onChange={v => patch({ effect: { panAmplitude: v } })} /><RangeField label={t.tiltAmplitude} value={s.effect.tiltAmplitude} min={0} max={90} unit="°" onChange={v => patch({ effect: { tiltAmplitude: v } })} /></>}
        <p className="hint">{t.effectHelp}</p>
      </section>
    </fieldset>
  </aside>;
}
