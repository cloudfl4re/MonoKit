export type Effect = {
  brightness: 'none' | 'strobe' | 'breathe' | 'chase'; period: number; frequency: number;
  rainbow: boolean; swing: boolean; panAmplitude: number; tiltAmplitude: number;
  phase: number; chaseCount: number; startTime: number;
};
export type LightingState = {
  enabled: boolean; color: number; intensity: number; pan: number; tilt: number;
  angle: number; length: number; effect: Effect; revision: number;
};
export type Fixture = {
  id: string; name: string; dimension: string; x: number; y: number; z: number;
  kind: 'profile' | 'laser' | 'q7' | 'line'; facing: string; state: LightingState; loaded: boolean;
};
export type Group = { id: string; name: string; fixtures: string[] };
export type Scene = { id: string; name: string; savedAt: number; fixtures: number };
export type Snapshot = {
  type: 'state'; version: number; revision: number; webStatus: string; udpPort: number;
  fixtures: Fixture[]; groups: Group[]; scenes: Scene[];
  clients: { id: string; name: string; connected: boolean; fixtures: number }[];
};
export type Patch = Partial<Omit<LightingState, 'effect' | 'revision'>> & { effect?: Partial<Effect> };
export type Result = { type: 'result'; requestId: string; ok: boolean; message?: string };
export type Send = (op: string, data: object) => Promise<Result>;
export type ConsoleApi = {
  status: 'idle' | 'connecting' | 'ready' | 'closed';
  snapshot?: Snapshot;
  notice?: { message: string; error: boolean };
  connect: (token: string) => void;
  disconnect: () => void;
  send: Send;
  dismiss: () => void;
};
