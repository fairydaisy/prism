#!/usr/bin/env node
/**
 * 大肥鱼 · 远端解析服务（零依赖，Node 14+）
 *
 * 手机 App 自己抓不到正文时（知乎、小红书都要登录），可以把链接交给这里：
 *   手机 → POST {"url": "https://..."} → 这里抓 → 返回 {"title","text","site"}
 *
 * 用法：
 *   1. 需要登录态的站点，把 Cookie 填进 toolchain/parse-cookies.json
 *      { "zhihu.com": "z_c0=xxx; d_c0=yyy; _xsrf=zzz", "xiaohongshu.com": "web_session=..." }
 *   2. node tools/parse-server.js
 *   3. 把打印出来的 http://<电脑IP>:8787/parse 填到手机「设置 → 链接解析 → 解析服务地址」
 *
 * 自测：
 *   curl -X POST http://127.0.0.1:8787/parse -H "Content-Type: application/json" ^
 *        -d "{\"url\":\"https://sspai.com/post/1\"}"
 */

const http = require('http');
const https = require('https');
const fs = require('fs');
const os = require('os');
const path = require('path');
const { execFile } = require('child_process');
const { URL } = require('url');

const PORT = Number(process.env.PARSE_PORT || 8787);
const MAX_CHARS = 12000;
const COOKIE_FILE = path.join(__dirname, '..', 'toolchain', 'parse-cookies.json');
const UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) ' +
    'Chrome/124.0.0.0 Safari/537.36';

function loadCookies() {
    try {
        return JSON.parse(fs.readFileSync(COOKIE_FILE, 'utf8'));
    } catch (e) {
        return {};
    }
}

function cookieFor(url) {
    const jar = loadCookies();
    const host = new URL(url).hostname;
    for (const k of Object.keys(jar)) {
        if (host === k || host.endsWith('.' + k) || host.endsWith(k)) return jar[k];
    }
    return '';
}

/** 跟随重定向抓页面，返回 { body, finalUrl } */
function fetchPage(start, depth = 0) {
    return new Promise((resolve, reject) => {
        if (depth > 5) return reject(new Error('重定向太多次'));
        const u = new URL(start);
        const mod = u.protocol === 'https:' ? https : http;
        const headers = {
            'User-Agent': UA,
            'Accept': 'text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8',
            'Accept-Language': 'zh-CN,zh;q=0.9,en;q=0.8',
            'Referer': u.origin + '/'
        };
        const ck = cookieFor(start);
        if (ck) headers['Cookie'] = ck;

        const req = mod.request(u, { method: 'GET', headers, timeout: 20000 }, (res) => {
            if (res.statusCode >= 300 && res.statusCode < 400 && res.headers.location) {
                res.resume();
                const next = new URL(res.headers.location, u).toString();
                if (isLoginWall(next)) {
                    return reject(new Error('被重定向到登录/首页（' + next + '），需要 Cookie'));
                }
                return resolve(fetchPage(next, depth + 1));
            }
            if (res.statusCode !== 200) {
                res.resume();
                return reject(new Error('HTTP ' + res.statusCode));
            }
            let data = '';
            res.setEncoding('utf8');
            res.on('data', (c) => { data += c; });
            res.on('end', () => resolve({ body: data, finalUrl: start }));
        });
        req.on('timeout', () => req.destroy(new Error('超时')));
        req.on('error', reject);
        req.end();
    });
}

function isLoginWall(u) {
    return /\/signin|\/login|\/account\/unhuman|redirectPath/i.test(u) ||
        /^https?:\/\/(www\.)?zhihu\.com\/?$/.test(u);
}

function decode(s) {
    return String(s || '')
        .replace(/&nbsp;/g, ' ').replace(/&lt;/g, '<').replace(/&gt;/g, '>')
        .replace(/&quot;/g, '"').replace(/&#39;/g, "'").replace(/&amp;/g, '&')
        .replace(/&#x([0-9a-f]+);/gi, (_, h) => String.fromCharCode(parseInt(h, 16)))
        .replace(/&#(\d+);/g, (_, d) => String.fromCharCode(Number(d)));
}

function strip(html) {
    return decode(html
        .replace(/<script[\s\S]*?<\/script>/gi, ' ')
        .replace(/<style[\s\S]*?<\/style>/gi, ' ')
        .replace(/<br\s*\/?>/gi, '\n')
        .replace(/<\/(p|div|li|h\d|blockquote)>/gi, '\n')
        .replace(/<[^>]+>/g, ' '))
        .replace(/[ \t\u00a0]+/g, ' ')
        .replace(/\n{3,}/g, '\n\n')
        .trim();
}

function meta(html, prop) {
    const re = new RegExp('<meta[^>]+(?:property|name)=["\']' + prop + '["\'][^>]*content=["\']([^"\']*)', 'i');
    const m = html.match(re);
    if (m) return decode(m[1]);
    const re2 = new RegExp('<meta[^>]+content=["\']([^"\']*)["\'][^>]*(?:property|name)=["\']' + prop + '["\']', 'i');
    const m2 = html.match(re2);
    return m2 ? decode(m2[1]) : '';
}

/** 知乎：<script id="js-initialData"> 里有结构化正文 */
function zhihuEmbedded(html) {
    const m = html.match(/<script[^>]+id=["']js-initialData["'][^>]*>([\s\S]*?)<\/script>/i);
    if (!m) return '';
    try {
        const state = JSON.parse(m[1]);
        const ent = (state.initialState && state.initialState.entities) || {};
        let best = '';
        for (const group of ['answers', 'articles', 'questions']) {
            const obj = ent[group] || {};
            for (const id of Object.keys(obj)) {
                const node = obj[id] || {};
                const c = node.content || node.excerpt || '';
                if (strip(c).length > best.length) best = strip(c);
            }
        }
        return best;
    } catch (e) {
        return '';
    }
}

/** 小红书：__INITIAL_STATE__ 里的笔记详情 */
function xhsEmbedded(html) {
    const idx = html.indexOf('window.__INITIAL_STATE__');
    if (idx < 0) return '';
    const start = html.indexOf('{', idx);
    if (start < 0) return '';
    let depth = 0, end = -1, inStr = false, esc = false;
    for (let i = start; i < html.length; i++) {
        const ch = html[i];
        if (inStr) {
            if (esc) esc = false;
            else if (ch === '\\') esc = true;
            else if (ch === '"') inStr = false;
            continue;
        }
        if (ch === '"') inStr = true;
        else if (ch === '{') depth++;
        else if (ch === '}') { depth--; if (depth === 0) { end = i; break; } }
    }
    if (end < 0) return '';
    try {
        const state = JSON.parse(html.slice(start, end + 1).replace(/\bundefined\b/g, 'null'));
        const map = (state.note && (state.note.noteDetailMap || state.noteDetailMap)) || {};
        for (const id of Object.keys(map)) {
            const note = map[id] && map[id].note;
            if (!note) continue;
            const parts = [];
            if (note.title) parts.push(note.title);
            if (note.desc) parts.push(note.desc);
            if (Array.isArray(note.tagList)) parts.push(note.tagList.map((t) => '#' + (t.name || '')).join(' '));
            const text = parts.join('\n\n').trim();
            if (text.length >= 40) return text;
        }
    } catch (e) { /* 忽略 */ }
    return '';
}

function extract(html, url) {
    const host = new URL(url).hostname;
    const title = meta(html, 'og:title') ||
        decode((html.match(/<title[^>]*>([\s\S]*?)<\/title>/i) || [, ''])[1]).trim();

    let text = '';
    if (host.includes('zhihu')) text = zhihuEmbedded(html);
    if (!text && (host.includes('xiaohongshu') || host.includes('xhslink'))) text = xhsEmbedded(html);

    if (!text) {
        const art = html.match(/<article[^>]*>([\s\S]*?)<\/article>/i);
        if (art) text = strip(art[1]);
    }
    if (!text) {
        const ps = html.match(/<p[^>]*>[\s\S]*?<\/p>/gi) || [];
        text = ps.map(strip).filter((s) => s.length > 12).join('\n\n');
    }
    if (!text) text = meta(html, 'og:description');
    return { title: title.replace(/\s*[-_|].*知乎.*$/, '').trim(), text: text.slice(0, MAX_CHARS), site: host };
}

function isVideoUrl(u) {
    return /(?:bilibili\.com|b23\.tv|youtube\.com|youtu\.be|douyin\.com|iesdouyin\.com)/i.test(u);
}

function findYtDlp() {
    const local = path.join(__dirname, '..', 'toolchain', process.platform === 'win32' ? 'yt-dlp.exe' : 'yt-dlp');
    if (fs.existsSync(local)) return local;
    return 'yt-dlp';
}

function runCmd(bin, args, timeoutMs = 45000) {
    return new Promise((resolve, reject) => {
        execFile(bin, args, { timeout: timeoutMs, maxBuffer: 10 * 1024 * 1024 }, (err, stdout, stderr) => {
            if (err) return reject(new Error((stderr || err.message || 'cmd failed').trim().slice(0, 240)));
            resolve({ stdout: String(stdout || ''), stderr: String(stderr || '') });
        });
    });
}

function parseSubtitleFile(filePath) {
    const raw = fs.readFileSync(filePath, 'utf8');
    const ext = path.extname(filePath).toLowerCase();
    const lines = [];
    if (ext === '.json3' || raw.trim().startsWith('{')) {
        try {
            const root = JSON.parse(raw);
            for (const ev of (root.events || [])) {
                const segs = ev.segs || [];
                const t = segs.map((s) => s.utf8 || '').join('').replace(/\s+/g, ' ').trim();
                if (t) lines.push(t);
            }
        } catch (e) { /* ignore */ }
    } else {
        for (const ln of raw.split(/\r?\n/)) {
            const s = ln.trim();
            if (!s || /^WEBVTT/i.test(s) || /^\d+$/.test(s) || /-->/.test(s) || /^(Kind|Language|NOTE):/i.test(s)) continue;
            const clean = decode(s.replace(/<[^>]+>/g, '')).replace(/\s+/g, ' ').trim();
            if (clean) lines.push(clean);
        }
    }
    const dedup = [];
    let last = '';
    for (const ln of lines) {
        if (ln === last) continue;
        if (last && ln.startsWith(last) && ln.length - last.length <= 24) {
            dedup[dedup.length - 1] = ln;
        } else {
            dedup.push(ln);
        }
        last = ln;
    }
    return dedup.join('\n').trim();
}

function loadAsrConfig() {
    const jar = loadCookies();
    const asr = jar._asr || {};
    return {
        apiKey: process.env.SILICONFLOW_API_KEY || process.env.ASR_API_KEY || asr.apiKey || '',
        baseUrl: asr.baseUrl || 'https://api.siliconflow.cn/v1/audio/transcriptions',
        model: asr.model || 'FunAudioLLM/SenseVoiceSmall'
    };
}

function transcribeAudioFile(audioPath, asr) {
    return new Promise((resolve, reject) => {
        if (!asr.apiKey) return reject(new Error('未配置 ASR Key'));
        const u = new URL(asr.baseUrl);
        const mod = u.protocol === 'https:' ? https : http;
        const boundary = '----JarvisAsr' + Date.now().toString(16);
        const fileName = path.basename(audioPath);
        const audioBuf = fs.readFileSync(audioPath);

        const head = Buffer.from(
            `--${boundary}\r\n` +
            `Content-Disposition: form-data; name="model"\r\n\r\n${asr.model}\r\n` +
            `--${boundary}\r\n` +
            `Content-Disposition: form-data; name="file"; filename="${fileName}"\r\n` +
            `Content-Type: application/octet-stream\r\n\r\n`
        );
        const tail = Buffer.from(`\r\n--${boundary}--\r\n`);
        const body = Buffer.concat([head, audioBuf, tail]);

        const req = mod.request(u, {
            method: 'POST',
            timeout: 90000,
            headers: {
                'Authorization': `Bearer ${asr.apiKey}`,
                'Content-Type': `multipart/form-data; boundary=${boundary}`,
                'Content-Length': body.length
            }
        }, (res) => {
            let data = '';
            res.setEncoding('utf8');
            res.on('data', (c) => { data += c; });
            res.on('end', () => {
                if (res.statusCode < 200 || res.statusCode >= 300) {
                    return reject(new Error(`ASR HTTP ${res.statusCode}: ${data.slice(0, 120)}`));
                }
                try {
                    const obj = JSON.parse(data);
                    resolve(String(obj.text || '').trim());
                } catch (e) {
                    reject(new Error('ASR 返回非 JSON'));
                }
            });
        });
        req.on('timeout', () => req.destroy(new Error('ASR 超时')));
        req.on('error', reject);
        req.write(body);
        req.end();
    });
}

async function parseVideoWithYtDlp(targetUrl) {
    const bin = findYtDlp();
    const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'jarvis-vid-'));
    try {
        const metaArgs = [
            '--dump-single-json',
            '--write-subs',
            '--write-auto-subs',
            '--sub-langs', 'zh-Hans,zh-CN,zh,zh-Hant,en',
            '--skip-download',
            '--no-playlist',
            '-o', path.join(tmpDir, '%(id)s.%(ext)s'),
            targetUrl
        ];
        const jar = loadCookies();
        if (jar._ytDlpCookies && fs.existsSync(jar._ytDlpCookies)) {
            metaArgs.unshift('--cookies', jar._ytDlpCookies);
        }
        const { stdout } = await runCmd(bin, metaArgs, 45000);
        const info = JSON.parse(stdout.trim().split('\n').pop());
        const title = String(info.title || '').trim();
        const author = String(info.uploader || info.channel || '').trim();
        const desc = String(info.description || '').trim();
        const site = new URL(targetUrl).hostname;

        let transcript = '';
        const files = fs.readdirSync(tmpDir);
        const subFile = files.find((f) => /\.(vtt|srt|json3)$/i.test(f));
        if (subFile) {
            transcript = parseSubtitleFile(path.join(tmpDir, subFile));
        }

        const asr = loadAsrConfig();
        if (!transcript && asr.apiKey) {
            try {
                const audioOut = path.join(tmpDir, 'audio.%(ext)s');
                const dlArgs = ['-f', 'ba[filesize<25M]/ba/best', '--no-playlist', '-o', audioOut, targetUrl];
                if (jar._ytDlpCookies && fs.existsSync(jar._ytDlpCookies)) {
                    dlArgs.unshift('--cookies', jar._ytDlpCookies);
                }
                await runCmd(bin, dlArgs, 90000);
                const audioFile = fs.readdirSync(tmpDir).find((f) => /^audio\./i.test(f));
                if (audioFile) {
                    transcript = await transcribeAudioFile(path.join(tmpDir, audioFile), asr);
                }
            } catch (e) {
                console.log('[asr skip] %s', e.message);
            }
        }

        const parts = [`【视频信息】\n标题：${title}${author ? `\n作者：${author}` : ''}`];
        if (desc) parts.push(`【视频简介】\n${desc.slice(0, 1800)}`);
        if (transcript) parts.push(`【字幕/口播逐字稿】\n${transcript}`);
        const text = parts.join('\n\n').slice(0, MAX_CHARS);
        return { ok: text.length >= 20, title, author, text, site };
    } finally {
        fs.rmSync(tmpDir, { recursive: true, force: true });
    }
}

function lanAddresses() {
    const out = [];
    const nets = os.networkInterfaces();
    for (const name of Object.keys(nets)) {
        for (const ni of nets[name] || []) {
            if (ni.family === 'IPv4' && !ni.internal) out.push(ni.address);
        }
    }
    return out;
}

const server = http.createServer((req, res) => {
    const send = (code, obj) => {
        res.writeHead(code, { 'Content-Type': 'application/json; charset=utf-8' });
        res.end(JSON.stringify(obj));
    };

    if (req.method === 'GET' && (req.url === '/health' || req.url === '/')) {
        return send(200, { ok: true, service: 'jarvis-parse', time: new Date().toISOString() });
    }
    if (req.method !== 'POST' || !req.url.startsWith('/parse')) {
        return send(404, { ok: false, error: '用 POST /parse' });
    }

    let raw = '';
    req.on('data', (c) => { raw += c; if (raw.length > 1e6) req.destroy(); });
    req.on('end', async () => {
        let target = '';
        try {
            target = (JSON.parse(raw || '{}').url || '').trim();
        } catch (e) {
            return send(400, { ok: false, error: 'body 不是 JSON' });
        }
        if (!/^https?:\/\//i.test(target)) return send(400, { ok: false, error: 'url 不对' });

        const t0 = Date.now();
        try {
            if (isVideoUrl(target)) {
                try {
                    const vr = await parseVideoWithYtDlp(target);
                    if (vr.ok) {
                        const cost = Date.now() - t0;
                        console.log('[vid-ok] %dms %s -> %d 字', cost, target, vr.text.length);
                        return send(200, { ok: true, title: vr.title, author: vr.author, text: vr.text, site: vr.site });
                    }
                } catch (ve) {
                    console.log('[yt-dlp fallback] %s', ve.message);
                }
            }
            const page = await fetchPage(target);
            const r = extract(page.body, page.finalUrl);
            const cost = Date.now() - t0;
            if (!r.text || r.text.length < 60) {
                console.log('[miss] %dms %s -> %d 字', cost, target, r.text.length);
                return send(200, { ok: false, reason: '没取到正文（可能要登录，填 parse-cookies.json）', site: r.site });
            }
            console.log('[ok]   %dms %s -> %d 字', cost, target, r.text.length);
            return send(200, { ok: true, title: r.title, text: r.text, site: r.site });
        } catch (e) {
            console.log('[fail] %s %s', target, e.message);
            return send(200, { ok: false, reason: e.message });
        }
    });
});

server.listen(PORT, '0.0.0.0', () => {
    const ips = lanAddresses();
    console.log('大肥鱼解析服务已启动，端口 %d', PORT);
    console.log('  本机自测 : http://127.0.0.1:%d/parse', PORT);
    ips.forEach((ip) => console.log('  手机填这个 : http://%s:%d/parse', ip, PORT));
    const ck = loadCookies();
    const keys = Object.keys(ck);
    console.log('  Cookie  : %s', keys.length ? keys.join(', ') : '无（知乎/小红书会抓不到正文）');
});
