import type { Fixture, Snapshot } from '../types';

export function createDemoSnapshot(): Snapshot {
  const lights: { name: string; kind: Fixture['kind']; color: number; intensity: number; pan: number; enabled: boolean }[] = [
    { name: '面光 / 左侧', kind: 'profile', color: 0xffd49a, intensity: 0.8, pan: 25, enabled: true },
    { name: '面光 / 右侧', kind: 'profile', color: 0xffd49a, intensity: 0.8, pan: -25, enabled: true },
    { name: '侧光 / 左侧', kind: 'line', color: 0xc8dce8, intensity: 0.6, pan: 45, enabled: true },
    { name: '侧光 / 右侧', kind: 'line', color: 0xc8dce8, intensity: 0.6, pan: -45, enabled: true },
    { name: '后场 / Q7 A', kind: 'q7', color: 0x89b6ad, intensity: 0.45, pan: 15, enabled: true },
    { name: '后场 / Q7 B', kind: 'q7', color: 0x89b6ad, intensity: 0.45, pan: -15, enabled: true },
    { name: '激光 / 左侧', kind: 'laser', color: 0xbdce93, intensity: 0.7, pan: 30, enabled: false },
    { name: '激光 / 右侧', kind: 'laser', color: 0xbdce93, intensity: 0.7, pan: -30, enabled: false },
  ];
  return {
    type: 'state', version: 1, revision: 1, webStatus: 'demo', udpPort: 2300,
    fixtures: lights.map((light, i) => ({
      id: `demo-light-${i + 1}`, name: light.name, dimension: 'minecraft:overworld',
      x: i % 2 ? 12 : -12, y: 76, z: 16 + Math.floor(i / 2) * 8, kind: light.kind, facing: 'north', loaded: true,
      state: {
        enabled: light.enabled, color: light.color, intensity: light.intensity, pan: light.pan, tilt: -35,
        angle: light.kind === 'laser' ? 0.5 : light.kind === 'q7' ? 35 : 12, length: 32, revision: 1,
        effect: { brightness: 'none', period: 4, frequency: 6, rainbow: false, swing: false, panAmplitude: 30, tiltAmplitude: 15, phase: 0, chaseCount: 1, startTime: 0 },
      },
    })),
    groups: [
      { id: 'demo-front', name: '前场面光', fixtures: ['demo-light-1', 'demo-light-2'] },
      { id: 'demo-side', name: '两侧轮廓', fixtures: ['demo-light-3', 'demo-light-4'] },
      { id: 'demo-wash', name: '后场染色', fixtures: ['demo-light-5', 'demo-light-6'] },
      { id: 'demo-laser', name: '激光阵列', fixtures: ['demo-light-7', 'demo-light-8'] },
    ],
    scenes: [
      { id: 'demo-warm', name: '入场 / 暖白', savedAt: new Date('2026-11-20T19:30:00+08:00').getTime(), fixtures: 8 },
      { id: 'demo-show', name: '演出 / 呼吸', savedAt: new Date('2026-11-20T19:35:00+08:00').getTime(), fixtures: 8 },
      { id: 'demo-dark', name: '谢幕 / 熄灯', savedAt: new Date('2026-11-20T19:40:00+08:00').getTime(), fixtures: 8 },
    ],
    clients: [{ id: 'demo-operator', name: 'cloudfl4re', connected: true, fixtures: 8 }, { id: 'demo-audience', name: 'StageViewer', connected: true, fixtures: 8 }],
  };
}
