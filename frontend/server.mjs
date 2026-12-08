import http from 'node:http';
import { readFile } from 'node:fs/promises';

const port = Number(process.env.FRONTEND_PORT || 4173);
const files = {
  '/': ['index.html', 'text/html'],
  '/app.js': ['app.js', 'text/javascript'],
  '/styles.css': ['styles.css', 'text/css']
};

http.createServer(async (req, res) => {
  const path = new URL(req.url, 'http://localhost').pathname;
  if (req.headers.host !== `127.0.0.1:${port}` && req.headers.host !== `localhost:${port}`) {
    res.writeHead(403).end();
    return;
  }
  if (req.headers.origin && req.headers.origin !== `http://${req.headers.host}`) {
    res.writeHead(403).end();
    return;
  }

  if (/^\/(auth\/(login|register|refresh)$|api\/v1\/)/.test(path)) {
    const headers = { host: '127.0.0.1:18080' };
    for (const name of ['accept', 'authorization', 'content-type', 'content-length', 'idempotency-key']) {
      if (req.headers[name]) headers[name] = req.headers[name];
    }
    const gateway = http.request({
      hostname: '127.0.0.1', port: 18080, path: req.url, method: req.method, headers, timeout: 20000
    }, upstream => {
      res.writeHead(upstream.statusCode, {
        'content-type': upstream.headers['content-type'] || 'application/json',
        'cache-control': 'no-store'
      });
      upstream.pipe(res);
    });
    gateway.on('timeout', () => gateway.destroy());
    gateway.on('error', () => {
      if (res.headersSent) return res.destroy();
      res.writeHead(502, { 'content-type': 'application/json' }).end(
        JSON.stringify({ message: 'The local loan gateway is unavailable. Try again shortly.' })
      );
    });
    res.on('close', () => gateway.destroy());
    req.pipe(gateway);
    return;
  }

  const file = Object.hasOwn(files, path) ? files[path] :
    /^\/(login|register|apply|loan\/[a-f0-9-]+)$/i.test(path) && files['/'];
  if (!file || req.method !== 'GET') return res.writeHead(404).end();
  try {
    const body = await readFile(new URL(`./public/${file[0]}`, import.meta.url));
    res.writeHead(200, {
      'content-type': `${file[1]}; charset=utf-8`,
      'cache-control': 'no-store',
      'content-security-policy': "default-src 'self'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'",
      'x-content-type-options': 'nosniff'
    }).end(body);
  } catch {
    res.writeHead(500).end();
  }
}).listen(port, '127.0.0.1', () => {
  console.log(`YeloBank frontend at http://127.0.0.1:${port}`);
});
