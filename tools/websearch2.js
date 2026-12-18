// 补充两种检索通道：
//   node tools/websearch.js bing "查询词"     -> cn.bing.com
//   node tools/websearch.js ghhtml "查询词"   -> github.com 网页搜索（API 配额用尽时兜底）
const https = require('https');

const UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36';

function get(url, headers = {}) {
  return new Promise((resolve, reject) => {
    const req = https.get(url, {
      headers: Object.assign({
        'User-Agent': UA,
        'Accept-Language': 'zh-CN,zh;q=0.9,en;q=0.8',
        'Accept': 'text/html,application/xhtml+xml'
      }, headers)
    }, (res) => {
      if (res.statusCode >= 300 && res.statusCode < 400 && res.headers.location) {
        res.resume();
        const next = res.headers.location.startsWith('http') ? res.headers.location : new URL(res.headers.location, url).href;
        return get(next, headers).then(resolve, reject);
      }
      const chunks = [];
      res.on('data', (c) => chunks.push(c));
      res.on('end', () => resolve({ status: res.statusCode, body: Buffer.concat(chunks).toString('utf8') }));
    });
    req.on('error', reject);
    req.setTimeout(25000, () => req.destroy(new Error('timeout')));
  });
}

function plain(s) {
  return s.replace(/<[^>]+>/g, ' ')
    .replace(/&amp;/g, '&').replace(/&lt;/g, '<').replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"').replace(/&#39;/g, "'").replace(/&nbsp;/g, ' ')
    .replace(/\s+/g, ' ').trim();
}

async function bing(q) {
  const r = await get('https://cn.bing.com/search?q=' + encodeURIComponent(q) + '&ensearch=0');
  console.log('HTTP ' + r.status + ' len=' + r.body.length);
  const blocks = r.body.split(/<li class="b_algo"/).slice(1);
  let i = 0;
  for (const b of blocks) {
    const a = b.match(/<h2[^>]*>\s*<a[^>]+href="([^"]+)"[^>]*>([\s\S]*?)<\/a>/);
    if (!a) continue;
    const sn = b.match(/<p[^>]*>([\s\S]*?)<\/p>/);
    i++;
    console.log(`${i}. ${plain(a[2])}
   ${a[1]}
   ${plain(sn ? sn[1] : '').slice(0, 170)}`);
    if (i >= 10) break;
  }
  if (!i) console.log(plain(r.body).slice(0, 500));
}

async function ghhtml(q) {
  const r = await get('https://github.com/search?q=' + encodeURIComponent(q) + '&type=repositories');
  console.log('HTTP ' + r.status + ' len=' + r.body.length);
  const names = [...r.body.matchAll(/"hl_name":"([^"]+)"/g)]
    .map((m) => m[1].replace(/\\u003c\/?em\\u003e/g, '').replace(/\\u003c[^\\]*\\u003e/g, ''));
  const stars = [...r.body.matchAll(/"followers":(\d+)/g)].map((m) => m[1]);
  if (!names.length) {
    const alt = [...r.body.matchAll(/href="\/([\w.-]+\/[\w.-]+)"[^>]*>\s*<span[^>]*>([\s\S]{0,80}?)<\/span>/g)];
    console.log('fallback matches: ' + alt.length);
    alt.slice(0, 10).forEach((m, i) => console.log(`${i + 1}. ${m[1]}  ${plain(m[2])}`));
    return;
  }
  names.slice(0, 10).forEach((n, i) => console.log(`${i + 1}. ${n}${stars[i] ? '  ★' + stars[i] : ''}`));
}

const [mode, ...rest] = process.argv.slice(2);
const q = rest.join(' ');
if (!q) { console.log('usage: bing|ghhtml "query"'); process.exit(1); }
const fn = mode === 'ghhtml' ? ghhtml : bing;
fn(q).catch((e) => console.log('ERR ' + e.message));
