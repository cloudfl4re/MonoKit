import { useEffect, useId, useRef, useState } from 'react';

export function RangeField({ label, value, min, max, step = 1, unit = '', onChange }: {
  label: string; value: number; min: number; max: number; step?: number; unit?: string; onChange: (value: number) => void;
}) {
  const id = useId();
  const [draft, setDraft] = useState(String(value));
  const editing = useRef(false);
  useEffect(() => { if (!editing.current) setDraft(String(Number(value.toFixed(2)))); }, [value]);
  function commit() {
    editing.current = false;
    const number = Number(draft);
    if (draft.trim() && Number.isFinite(number) && number >= min && number <= max) onChange(number);
    else setDraft(String(value));
  }
  const parsed = Number(draft);
  const current = draft.trim() && Number.isFinite(parsed) ? Math.min(max, Math.max(min, parsed)) : value;
  return <div className="range-field">
    <div className="field-heading"><label htmlFor={id}>{label}</label><div className="number-unit">
      <input id={id} type="number" min={min} max={max} step={step} value={draft}
        onFocus={() => editing.current = true} onChange={e => setDraft(e.target.value)} onBlur={commit}
        onKeyDown={e => { if (e.key === 'Enter') e.currentTarget.blur(); }} /><span>{unit}</span>
    </div></div>
    <div className="range-track"><span className="range-fill" aria-hidden="true" style={{ transform: `scaleX(${(current - min) / (max - min)})` }} />
      <input aria-label={label} aria-valuetext={`${current} ${unit}`} type="range" min={min} max={max} step={step} value={current}
        onPointerDown={e => { editing.current = true; e.currentTarget.setPointerCapture(e.pointerId); }} onPointerUp={() => editing.current = false}
        onPointerCancel={() => editing.current = false} onBlur={() => editing.current = false}
        onChange={e => { setDraft(e.target.value); onChange(Number(e.target.value)); }} />
    </div>
  </div>;
}
