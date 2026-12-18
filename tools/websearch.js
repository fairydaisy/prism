// 本机没有可用代理，靠 Node 的 OpenSSL 通道直接抓搜索页 / GitHub API。
// 用法：node tools/websearch.js ddg "查询词"
//       node tools/websearch.js gh  "查询词"
const https = require('https');

const UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36';

function get(url, headers = {}) {
  return new Promise((resolve, reject) => {
    const req = https.get(url, { headers: Object.assign({ 'User-Agent': UA, 'Accept-Language': 'zh-CN,zh;q=0.9,en;q=0.8' }, headers) }, (res) => {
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
    req.setTimeout(20000, () => { req.destroy(new Error('timeout')); });
  });
}

function decode(s) {
  return s.replace(/<[^>]+>/g, '')
    .replace(/&amp;/g, '&').replace(/&lt;/g, '<').replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"').replace(/&#39;/g, "'").replace(/&hellip;/g, '…')
    .replace(/&#x27;/g, "'").replace(/\s+/g, ' ').trim();
}

async function ddg(q) {
  const r = await get('https://html.duckduckgo.com/html/?q=' + encodeURIComponent(q), { 'Content-Type': 'text/html' });
  if (r.status !== 200) return console.log('HTTP ' + r.status);
  const out = [];
  const re = /<a[^>]+class="result__a"[^>]+href="([^"]+)"[^>]*>([\s\S]*?)<\/a>[\s\S]*?(?:class="result__snippet"[^>]*>([\s\S]*?)<\/a>)?/g;
  let m;
  while ((m = re.exec(r.body)) && out.length < 8) {
    let link = m[1];
    const u = link.match(/uddg=([^&]+)/);
    if (u) link = decodeURIComponent(u[1]);
    out.push({ title: decode(m[2]), url: link, snippet: decode(m[3] || '') });
  }
  if (!out.length) console.log(r.body.slice(0, 600));
  out.forEach((o, i) => console.log(`${i + 1}. ${o.title}\n   ${o.url}\n   ${o.snippet.slice(0, 160)}`));
}

async function gh(q) {
  const url = 'https://api.github.com/search/repositories?sort=stars&order=desc&per_page=8&q=' + encodeURIComponent(q);
  const r = await get(url, { Accept: 'application/vnd.github+json' });
  if (r.status !== 200) return console.log('HTTP ' + r.status + ' ' + r.body.slice(0, 200));
  const j = JSON.parse(r.body);
  (j.items || []).forEach((it, i) => {
    console.log(`${i + 1}. ${it.full_name}  ★${it.stargazers_count}  ${it.language || ''}\n   ${it.html_url}\n   ${(it.description || '').slice(0, 150)}`);
  });
}

const [mode, ...rest] = process.argv.slice(2);
const q = rest.join(' ');
if (!q) { console.log('usage: node tools/websearch.js ddg|gh "query"'); process.exit(1); }
(mode === 'gh' ? gh(q) : ddg(q)).catch((e) => console.log('ERR ' + e.message));
