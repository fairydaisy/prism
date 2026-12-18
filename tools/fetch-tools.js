// 下载 Android 构建工具链（本机 schannel 坏了，只能用 Node 的 OpenSSL 通道）
// 用法: node tools/fetch-tools.js
const https = require('https');
const fs = require('fs');
const path = require('path');

const ROOT = path.resolve(__dirname, '..');
const DL = path.join(ROOT, 'toolchain', '_downloads');
fs.mkdirSync(DL, { recursive: true });

const TASKS = [
  {
    name: 'JDK 17 (Temurin)',
    url: 'https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jdk/hotspot/normal/eclipse',
    dest: path.join(DL, 'jdk17.zip'),
  },
  {
    name: 'Android cmdline-tools',
    url: 'https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip',
    dest: path.join(DL, 'cmdline-tools.zip'),
  },
  {
    name: 'Gradle 8.9',
    url: 'https://services.gradle.org/distributions/gradle-8.9-bin.zip',
    dest: path.join(DL, 'gradle-8.9-bin.zip'),
  },
];

function get(url, depth = 0) {
  return new Promise((resolve, reject) => {
    if (depth > 6) return reject(new Error('too many redirects: ' + url));
    const req = https.get(
      url,
      { headers: { 'User-Agent': 'node-fetch-tools/1.0', Accept: '*/*' }, timeout: 60000 },
      (res) => {
        if ([301, 302, 303, 307, 308].includes(res.statusCode)) {
          const loc = res.headers.location;
          res.resume();
          if (!loc) return reject(new Error('redirect without location: ' + url));
          return resolve(get(new URL(loc, url).toString(), depth + 1));
        }
        if (res.statusCode !== 200) {
          res.resume();
          return reject(new Error('HTTP ' + res.statusCode + ' for ' + url));
        }
        resolve(res);
      }
    );
    req.on('timeout', () => req.destroy(new Error('timeout: ' + url)));
    req.on('error', reject);
  });
}

async function download(task) {
  if (fs.existsSync(task.dest) && fs.statSync(task.dest).size > 1024 * 1024) {
    console.log('[skip] ' + task.name + ' 已存在 ' + mb(task.dest));
    return;
  }
  console.log('[get ] ' + task.name + ' <- ' + task.url);
  const res = await get(task.url);
  const total = parseInt(res.headers['content-length'] || '0', 10);
  const tmp = task.dest + '.part';
  const out = fs.createWriteStream(tmp);
  let done = 0;
  let lastLog = Date.now();
  res.on('data', (c) => {
    done += c.length;
    if (Date.now() - lastLog > 3000) {
      lastLog = Date.now();
      console.log('       ' + mb2(done) + (total ? ' / ' + mb2(total) : ''));
    }
  });
  await new Promise((resolve, reject) => {
    res.pipe(out);
    out.on('finish', resolve);
    out.on('error', reject);
    res.on('error', reject);
  });
  fs.renameSync(tmp, task.dest);
  console.log('[ok  ] ' + task.name + ' ' + mb(task.dest));
}

function mb(p) {
  return mb2(fs.statSync(p).size);
}
function mb2(n) {
  return (n / 1024 / 1024).toFixed(1) + 'MB';
}

(async () => {
  for (const t of TASKS) {
    try {
      await download(t);
    } catch (e) {
      console.error('[FAIL] ' + t.name + ': ' + e.message);
      process.exitCode = 1;
    }
  }
  console.log('done.');
})();
