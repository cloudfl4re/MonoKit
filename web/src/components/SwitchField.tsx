import { t } from '../strings';

export function SwitchField({ label, checked, onChange }: { label: string; checked: boolean; onChange: (checked: boolean) => void }) {
  return <label className="switch-field"><span>{label}</span><span className="switch-control">
    <span className="switch-state" aria-hidden="true">{checked ? t.enabledShort : t.disabledShort}</span>
    <input type="checkbox" role="switch" checked={checked} onChange={e => onChange(e.target.checked)} />
    <span className="switch-track" aria-hidden="true"><span /></span>
  </span></label>;
}
