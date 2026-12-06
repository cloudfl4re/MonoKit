import { mkdir, writeFile } from 'node:fs/promises';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { build } from 'vite';
import react from '@vitejs/plugin-react';

const webRoot = fileURLToPath(new URL('..', import.meta.url));
const target = resolve(webRoot, process.argv[2] || '../dist/MonoKit-控制台示例.html');
const result = await build({
  root: webRoot, configFile: false, plugins: [react()],
  build: {
    write: false, cssCodeSplit: false, sourcemap: false,
    lib: { entry: resolve(webRoot, 'src/demo/main.tsx'), name: 'MonoKitExample', formats: ['iife'] },
    rollupOptions: { output: { inlineDynamicImports: true } },
  },
  define: { 'process.env.NODE_ENV': JSON.stringify('production') },
});
const files = (Array.isArray(result) ? result : [result]).flatMap(bundle => bundle.output);
const script = files.filter(file => file.type === 'chunk').map(file => file.code).join('\n').replace(/<\/script/gi, '<\\/script');
const css = files.filter(file => file.type === 'asset' && file.fileName.endsWith('.css')).map(file => file.source).join('\n');
const html = `<!doctype html>
<html lang="zh-CN"><head><meta charset="UTF-8"><meta name="viewport" content="width=device-width, initial-scale=1.0"><meta name="theme-color" content="#151719"><meta name="author" content="cloudfl4re, FunnierStation"><title>MonoKit · 控制台交互示例</title><style>${css}</style></head><body><div id="root"></div><script>${script}</script></body></html>`;
await mkdir(dirname(target), { recursive: true });
await writeFile(target, html, 'utf8');
console.log(`Interactive example: ${target}`);
