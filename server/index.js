const express = require('express');
const http = require('http');
const WebSocket = require('ws');
const multer = require('multer');
const fs = require('fs');
const path = require('path');

const app = express();
const server = http.createServer(app);
const wss = new WebSocket.Server({ server });
const PORT = process.env.PORT || 3000;
const uploadDir = path.join(__dirname, 'uploads');
fs.mkdirSync(uploadDir, { recursive: true });
app.use(express.static(path.join(__dirname, 'public')));
app.use('/uploads', express.static(uploadDir));

const storage = multer.diskStorage({
  destination: (_, __, cb) => cb(null, uploadDir),
  filename: (_, file, cb) => cb(null, `${Date.now()}-${(file.originalname || 'clip.mp4').replace(/[^a-zA-Z0-9._-]/g, '_')}`)
});
const upload = multer({ storage, limits: { fileSize: 1024 * 1024 * 1024 } });
const devices = new Map();
const recordings = [];

function dashboard(payload) {
  const data = JSON.stringify(payload);
  for (const c of wss.clients) if (c.readyState === WebSocket.OPEN && c.role === 'dashboard') c.send(data);
}
function deviceList() { dashboard({ type: 'devices', devices: [...devices.keys()] }); }

wss.on('connection', ws => {
  ws.role = 'unknown';
  ws.on('message', raw => {
    let m; try { m = JSON.parse(raw.toString()); } catch { return; }
    if (m.type === 'register-device' && typeof m.deviceId === 'string') {
      ws.role = 'device'; ws.deviceId = m.deviceId.slice(0, 80);
      const old = devices.get(ws.deviceId); if (old && old !== ws) old.close();
      devices.set(ws.deviceId, ws); deviceList();
      dashboard({ type: 'device-status', deviceId: ws.deviceId, status: 'connected' });
    } else if (m.type === 'register-dashboard') {
      ws.role = 'dashboard';
      ws.send(JSON.stringify({ type: 'devices', devices: [...devices.keys()] }));
      ws.send(JSON.stringify({ type: 'recordings', recordings }));
    } else if (ws.role === 'dashboard' && ['start', 'stop'].includes(m.command)) {
      const target = devices.get(String(m.deviceId || ''));
      if (target && target.readyState === WebSocket.OPEN) target.send(JSON.stringify({ type: 'command', command: m.command }));
      ws.send(JSON.stringify({ type: 'command-result', command: m.command, deviceId: m.deviceId, delivered: !!target }));
    }
  });
  ws.on('close', () => {
    if (ws.role === 'device' && devices.get(ws.deviceId) === ws) {
      devices.delete(ws.deviceId); deviceList();
      dashboard({ type: 'device-status', deviceId: ws.deviceId, status: 'offline' });
    }
  });
});

app.post('/upload', upload.single('video'), (req, res) => {
  if (!req.file) return res.status(400).json({ error: 'No video file received' });
  const item = { name: req.file.filename, originalName: req.file.originalname,
    url: `/uploads/${encodeURIComponent(req.file.filename)}`, size: req.file.size,
    uploadedAt: new Date().toISOString() };
  recordings.unshift(item);
  dashboard({ type: 'new-recording', recording: item });
  res.json({ ok: true, recording: item });
});
app.get('/api/recordings', (_, res) => res.json(recordings));
server.listen(PORT, '0.0.0.0', () => console.log(`RemoteCam on http://localhost:${PORT}`));
