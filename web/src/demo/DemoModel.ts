import type { Group, LightingState, Patch, Snapshot } from '../types';
import { createDemoSnapshot } from './data';

type SavedScene = { states: Record<string, LightingState>; groups: Group[] };

export class DemoModel {
  snapshot: Snapshot = createDemoSnapshot();
  private sequence = 0;
  private readonly scenes = new Map<string, SavedScene>();

  constructor() {
    const warm = this.capture();
    const show = structuredClone(warm);
    Object.values(show.states).forEach(state => {
      state.enabled = true;
      state.effect.brightness = 'breathe';
      state.effect.swing = true;
    });
    const dark = structuredClone(warm);
    Object.values(dark.states).forEach(state => state.enabled = false);
    this.scenes.set('demo-warm', warm);
    this.scenes.set('demo-show', show);
    this.scenes.set('demo-dark', dark);
  }

  private capture(): SavedScene {
    return structuredClone({ states: Object.fromEntries(this.snapshot.fixtures.map(f => [f.id, f.state])), groups: this.snapshot.groups });
  }

  apply(op: string, payload: object) {
    const data = payload as { id?: string; ids?: string[]; name?: string; patch?: Patch };
    const next = structuredClone(this.snapshot);
    switch (op) {
      case 'fixture.patch':
        next.fixtures.forEach(f => {
          if (data.ids?.includes(f.id) && data.patch) f.state = { ...f.state, ...data.patch, effect: { ...f.state.effect, ...data.patch.effect }, revision: f.state.revision + 1 };
        });
        break;
      case 'fixture.rename':
        next.fixtures.forEach(f => { if (f.id === data.id) f.name = data.name!.trim(); });
        break;
      case 'group.save': {
        const group = { id: data.id || `demo-group-${++this.sequence}`, name: data.name!.trim(), fixtures: [...data.ids!] };
        const index = next.groups.findIndex(g => g.id === group.id);
        if (index === -1) next.groups.push(group);
        else next.groups[index] = group;
        break;
      }
      case 'group.delete':
        next.groups = next.groups.filter(g => g.id !== data.id);
        break;
      case 'scene.save': {
        const id = `demo-scene-${++this.sequence}`;
        this.scenes.set(id, this.capture());
        next.scenes.push({ id, name: data.name!.trim(), savedAt: Date.now(), fixtures: next.fixtures.length });
        break;
      }
      case 'scene.apply': {
        const scene = this.scenes.get(data.id!);
        if (!scene) return false;
        next.fixtures.forEach(f => { if (scene.states[f.id]) f.state = structuredClone(scene.states[f.id]); });
        next.groups = structuredClone(scene.groups);
        break;
      }
      case 'scene.rename':
        next.scenes.forEach(s => { if (s.id === data.id) s.name = data.name!.trim(); });
        break;
      case 'scene.delete':
        next.scenes = next.scenes.filter(s => s.id !== data.id);
        this.scenes.delete(data.id!);
        break;
      default:
        return false;
    }
    next.revision++;
    this.snapshot = next;
    return true;
  }
}
