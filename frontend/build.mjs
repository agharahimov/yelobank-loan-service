import { cp, mkdir } from 'node:fs/promises';

const output = new URL('./dist/', import.meta.url);
await mkdir(output, { recursive: true });
for (const name of ['index.html', 'app.js', 'styles.css']) {
  await cp(new URL(`./public/${name}`, import.meta.url), new URL(name, output));
}
