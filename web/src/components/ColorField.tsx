import { useEffect, useId, useState } from 'react';
import { t } from '../strings';

export function ColorField({ value, onChange }: { value: number; onChange: (value: number) => void }) {
  const id = useId();
  const color = `#${value.toString(16).padStart(6, '0').toUpperCase()}`;
  const [draft, setDraft] = useState(color);
  useEffect(() => setDraft(color), [color]);
  function commit() {
    if (/^#[\da-f]{6}$/i.test(draft)) {
      if (draft.toUpperCase() !== color) onChange(parseInt(draft.slice(1), 16));
    } else setDraft(color);
  }
  return <div className="color-field"><label htmlFor={id}>{t.color}</label><div className="color-inputs">
    <input id={id} type="color" value={color} onChange={e => { setDraft(e.target.value.toUpperCase()); onChange(parseInt(e.target.value.slice(1), 16)); }} />
    <input type="text" aria-label={t.colorCode} className="hex-input" value={draft} maxLength={7} spellCheck={false} onChange={e => setDraft(e.target.value)} onBlur={commit} onKeyDown={e => { if (e.key === 'Enter') e.currentTarget.blur(); }} />
  </div></div>;
}
