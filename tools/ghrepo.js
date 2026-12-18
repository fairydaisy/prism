// 抓 GitHub 仓库页的公开信息（星数/描述/许可证），不受 API 配额影响
// 用法：node tools/ghrepo.js owner/repo [owner/repo ...]
const https = require('https');

const UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36';

function get(url) {
  return new Promise((resolve, reject) => {
    const req = https.get(url, {
      headers: { 'User-Agent': UA, 'Accept-Language': 'zh-CN,zh;q=0.9,en;q=0.8', 'Accept': 'text/html' }
    }, (res) => {
      if (res.statusCode >= 300 && res.statusCode < 400 && res.headers.location) {
        res.resume();
        return get(res.headers.location).then(resolve, reject);
      }
      const chunks = [];
      res.on('data', (c) => chunks.push(c));
      res.on('end', () => resolve({ status: res.statusCode, body: Buffer.concat(chunks).toString('utf8') }));
    });
    req.on('error', reject);
    req.setTimeout(25000, () => req.destroy(new Error('timeout')));
  });
}

function pick(re, s, g = 1) {
  const m = s.match(re);
  return m ? m[g].replace(/\s+/g, ' ').trim() : '';
}

(async () => {
  for (const full of process.argv.slice(2)) {
    try {
      const { status, body } = await get('https://github.com/' + full);
      const stars = pick(/"stargazerCount":(\d+)/, body) || pick(/id="repo-stars-counter-star"[^>]*title="([^"]+)"/, body);
      const desc = pick(/<meta name="description" content="([^"]*)"/, body);
      const lic = pick(/>\s*([A-Za-z0-9.\-]{2,30} license)\s*</i, body);
      const lang = pick(/itemprop="programmingLanguage">([^<]+)</, body);
      console.log(`${full}  HTTP ${status}  ★${stars || '?'}  ${lang || ''}  ${lic || ''}`);
      console.log('   ' + desc.slice(0, 220));
    } catch (e) {
      console.log(full + '  ERR ' + e.message);
    }
  }
})();
