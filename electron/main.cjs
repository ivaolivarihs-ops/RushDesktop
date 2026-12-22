const { app, BrowserWindow, dialog, ipcMain, Menu, shell } = require('electron');
const fs = require('fs');
const path = require('path');

const APP_DATA_DIR = path.join(app.getPath('userData'), 'rush-data');
const ATTACHMENTS_DIR = path.join(APP_DATA_DIR, 'attachments');
const COLLECTION_FILE = path.join(APP_DATA_DIR, 'collection.json');
const WINDOW_STATE_FILE = path.join(APP_DATA_DIR, 'window-state.json');

const GITHUB_REPO_OWNER = 'ivaolivarihs-ops';
const GITHUB_REPO_NAME = 'RushDesktop';
const GITHUB_RELEASES_URL = `https://github.com/${GITHUB_REPO_OWNER}/${GITHUB_REPO_NAME}/releases`;
const GITHUB_RELEASES_API_URL = `https://api.github.com/repos/${GITHUB_REPO_OWNER}/${GITHUB_REPO_NAME}/releases?per_page=10`;
const IS_PORTABLE_BUILD = Boolean(process.env.PORTABLE_EXECUTABLE_DIR);

let autoUpdater = null;
try {
  ({ autoUpdater } = require('electron-updater'));
} catch {
  autoUpdater = null;
}

let mainWindow = null;
let pendingExternalFilePath = null;
let updateCheckScheduled = false;

const updateState = {
  status: 'idle',
  currentVersion: app.getVersion(),
  availableVersion: null,
  releaseDate: null,
  releaseNotes: null,
  releaseUrl: GITHUB_RELEASES_URL,
  fullInstallerBytes: null,
  progress: null,
  error: null,
  lastCheckedAt: null,
  includePrereleases: false,
  isPortable: IS_PORTABLE_BUILD,
  supportsInAppInstall: Boolean(autoUpdater && app.isPackaged && process.platform === 'win32' && !IS_PORTABLE_BUILD),
};

function broadcastUpdateState(patch) {
  if (patch && typeof patch === 'object') {
    Object.assign(updateState, patch);
  }
  updateState.currentVersion = app.getVersion();
  updateState.supportsInAppInstall = Boolean(
    autoUpdater && app.isPackaged && process.platform === 'win32' && !IS_PORTABLE_BUILD,
  );
  if (mainWindow && !mainWindow.isDestroyed()) {
    mainWindow.webContents.send('rush:update-status', { ...updateState });
  }
  return { ...updateState };
}

function normalizeReleaseNotes(notes) {
  if (!notes) return null;
  if (typeof notes === 'string') {
    return notes.replace(/<[^>]+>/g, '').trim() || null;
  }
  if (Array.isArray(notes)) {
    const joined = notes
      .map((entry) => (entry && typeof entry.note === 'string' ? entry.note.replace(/<[^>]+>/g, '').trim() : ''))
      .filter(Boolean)
      .join('\n\n');
    return joined || null;
  }
  return null;
}

function parseSemverTuple(raw) {
  const cleaned = String(raw || '').trim().replace(/^v/i, '');
  const m = cleaned.match(/^(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z.-]+))?/);
  if (!m) return null;
  return {
    core: [Number(m[1]), Number(m[2]), Number(m[3])],
    pre: m[4] ? m[4].split('.') : [],
  };
}

function compareSemverMain(a, b) {
  const pa = parseSemverTuple(a);
  const pb = parseSemverTuple(b);
  if (!pa || !pb) return 0;
  for (let i = 0; i < 3; i++) {
    if (pa.core[i] > pb.core[i]) return 1;
    if (pa.core[i] < pb.core[i]) return -1;
  }
  if (pa.pre.length === 0 && pb.pre.length > 0) return 1;
  if (pa.pre.length > 0 && pb.pre.length === 0) return -1;
  const len = Math.max(pa.pre.length, pb.pre.length);
  for (let i = 0; i < len; i++) {
    const x = pa.pre[i];
    const y = pb.pre[i];
    if (x === undefined) return -1;
    if (y === undefined) return 1;
    if (x === y) continue;
    const nx = /^\d+$/.test(x);
    const ny = /^\d+$/.test(y);
    if (nx && ny) return Number(x) > Number(y) ? 1 : -1;
    if (nx !== ny) return nx ? -1 : 1;
    return x > y ? 1 : -1;
  }
  return 0;
}

function getUpdaterToken() {
  return String(process.env.RUSH_GH_TOKEN || process.env.GH_TOKEN || '').trim() || null;
}

function formatUpdaterError(err) {
  const raw = err instanceof Error ? err.message : String(err || 'Update check failed.');
  if (/releases\.atom/i.test(raw) && /\b404\b/.test(raw)) {
    return `Cannot access GitHub Releases for ${GITHUB_REPO_OWNER}/${GITHUB_REPO_NAME} (HTTP 404). Make sure the repository is Public (or set RUSH_GH_TOKEN on Windows for a private repo).`;
  }
  if (/latest\.yml/i.test(raw) && /\b404\b/.test(raw)) {
    return `Latest GitHub Release is missing differential metadata (latest.yml). Run the "Release RUSH Windows Desktop (Differential Updates)" workflow to publish a release.`;
  }
  if (/\b404\b/.test(raw)) {
    return `GitHub Releases returned HTTP 404 for ${GITHUB_REPO_OWNER}/${GITHUB_REPO_NAME}. Make sure the repository is Public and has a published release.`;
  }
  if (/\b401\b|\b403\b/.test(raw)) {
    return `GitHub denied access to releases (${/\b401\b/.test(raw) ? 'HTTP 401' : 'HTTP 403'}). Check your RUSH_GH_TOKEN or repository visibility.`;
  }
  return raw.split('\nHeaders:')[0].trim().slice(0, 280);
}

async function checkViaGitHubApiFallback() {
  broadcastUpdateState({ status: 'checking', error: null });
  try {
    const token = getUpdaterToken();
    const headers = {
      Accept: 'application/vnd.github+json',
      'User-Agent': `RUSH-Desktop/${app.getVersion()}`,
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    };
    const response = await fetch(GITHUB_RELEASES_API_URL, { headers });
    if (!response.ok) {
      throw new Error(`GitHub Releases responded with HTTP ${response.status}`);
    }
    const data = await response.json();
    const list = Array.isArray(data) ? data : [];
    const eligible = list.filter((r) => {
      if (!r || r.draft) return false;
      if (!updateState.includePrereleases && r.prerelease) return false;
      return typeof r.tag_name === 'string' && parseSemverTuple(r.tag_name) !== null;
    });
    if (eligible.length === 0) {
      return broadcastUpdateState({
        status: 'up-to-date',
        availableVersion: null,
        releaseNotes: null,
        releaseDate: null,
        fullInstallerBytes: null,
        progress: null,
        lastCheckedAt: Date.now(),
        error: null,
      });
    }
    eligible.sort((a, b) => compareSemverMain(b.tag_name, a.tag_name));
    const latest = eligible[0];
    const latestVersion = String(latest.tag_name).replace(/^v/i, '');
    const setupAsset = Array.isArray(latest.assets)
      ? latest.assets.find((a) => typeof a.name === 'string' && /^RUSH-Setup-.*-x64\.exe$/i.test(a.name))
      : null;
    const hasUpdate = compareSemverMain(latestVersion, app.getVersion()) > 0;
    return broadcastUpdateState({
      status: hasUpdate ? 'available' : 'up-to-date',
      availableVersion: hasUpdate ? latestVersion : null,
      releaseDate: latest.published_at || null,
      releaseNotes: normalizeReleaseNotes(latest.body),
      releaseUrl: latest.html_url || GITHUB_RELEASES_URL,
      fullInstallerBytes: setupAsset && typeof setupAsset.size === 'number' ? setupAsset.size : null,
      progress: null,
      lastCheckedAt: Date.now(),
      error: null,
    });
  } catch (err) {
    return broadcastUpdateState({
      status: 'error',
      lastCheckedAt: Date.now(),
      error: formatUpdaterError(err),
    });
  }
}

function configureAutoUpdater() {
  if (!autoUpdater) return;
  autoUpdater.autoDownload = false;
  autoUpdater.autoInstallOnAppQuit = true;
  autoUpdater.allowPrerelease = updateState.includePrereleases;
  autoUpdater.allowDowngrade = false;
  // Explicitly keep Windows NSIS differential blockmap downloads enabled
  autoUpdater.disableDifferentialDownload = false;
  const token = getUpdaterToken();
  autoUpdater.setFeedURL({
    provider: 'github',
    owner: GITHUB_REPO_OWNER,
    repo: GITHUB_REPO_NAME,
    private: Boolean(token),
    ...(token ? { token } : {}),
  });

  autoUpdater.on('checking-for-update', () => {
    broadcastUpdateState({ status: 'checking', error: null });
  });

  autoUpdater.on('update-available', (info) => {
    const fileEntry = Array.isArray(info?.files) && info.files.length > 0 ? info.files[0] : null;
    const fullSize = fileEntry && typeof fileEntry.size === 'number' ? fileEntry.size : null;
    broadcastUpdateState({
      status: 'available',
      availableVersion: info?.version || null,
      releaseDate: info?.releaseDate || null,
      releaseNotes: normalizeReleaseNotes(info?.releaseNotes),
      releaseUrl: info?.version ? `${GITHUB_RELEASES_URL}/tag/v${info.version}` : GITHUB_RELEASES_URL,
      fullInstallerBytes: fullSize,
      progress: null,
      lastCheckedAt: Date.now(),
      error: null,
    });
  });

  autoUpdater.on('update-not-available', () => {
    broadcastUpdateState({
      status: 'up-to-date',
      availableVersion: null,
      releaseDate: null,
      releaseNotes: null,
      fullInstallerBytes: null,
      progress: null,
      lastCheckedAt: Date.now(),
      error: null,
    });
  });

  autoUpdater.on('download-progress', (prog) => {
    const total = typeof prog?.total === 'number' ? prog.total : 0;
    const full = updateState.fullInstallerBytes;
    const isDifferential = Boolean(full && total > 0 && total < full * 0.98);
    broadcastUpdateState({
      status: 'downloading',
      progress: {
        percent: typeof prog?.percent === 'number' ? Math.max(0, Math.min(100, prog.percent)) : 0,
        transferred: typeof prog?.transferred === 'number' ? prog.transferred : 0,
        total,
        bytesPerSecond: typeof prog?.bytesPerSecond === 'number' ? prog.bytesPerSecond : 0,
        isDifferential,
        fullInstallerBytes: full,
      },
      error: null,
    });
  });

  autoUpdater.on('update-downloaded', (info) => {
    broadcastUpdateState({
      status: 'downloaded',
      availableVersion: info?.version || updateState.availableVersion,
      releaseDate: info?.releaseDate || updateState.releaseDate,
      releaseNotes: normalizeReleaseNotes(info?.releaseNotes) || updateState.releaseNotes,
      progress: updateState.progress
        ? { ...updateState.progress, percent: 100 }
        : null,
      error: null,
    });
  });

  autoUpdater.on('error', (err) => {
    broadcastUpdateState({
      status: 'error',
      lastCheckedAt: Date.now(),
      error: formatUpdaterError(err),
    });
  });
}

async function runUpdateCheck() {
  if (autoUpdater && app.isPackaged && process.platform === 'win32' && !IS_PORTABLE_BUILD) {
    try {
      broadcastUpdateState({ status: 'checking', error: null });
      await autoUpdater.checkForUpdates();
      return { ...updateState };
    } catch (err) {
      return broadcastUpdateState({
        status: 'error',
        lastCheckedAt: Date.now(),
        error: formatUpdaterError(err),
      });
    }
  }
  return checkViaGitHubApiFallback();
}

function ensureDirs() {
  fs.mkdirSync(APP_DATA_DIR, { recursive: true });
  fs.mkdirSync(ATTACHMENTS_DIR, { recursive: true });
}

function sanitizeFileName(name) {
  return path.basename(String(name || '')).replace(/[<>:"/\\|?*\x00-\x1f]/g, '_');
}

function writeFileAtomic(targetPath, data) {
  const tmpPath = `${targetPath}.${Date.now()}.tmp`;
  fs.writeFileSync(tmpPath, data);
  fs.renameSync(tmpPath, targetPath);
}

function readWindowState() {
  try {
    const raw = fs.readFileSync(WINDOW_STATE_FILE, 'utf-8');
    const parsed = JSON.parse(raw);
    if (parsed && typeof parsed.width === 'number' && typeof parsed.height === 'number') {
      return parsed;
    }
  } catch {
    // Use defaults
  }
  return { width: 1280, height: 820 };
}

function saveWindowState(win) {
  if (!win || win.isDestroyed()) return;
  try {
    const bounds = win.getBounds();
    const state = {
      width: Math.max(920, bounds.width),
      height: Math.max(640, bounds.height),
      x: bounds.x,
      y: bounds.y,
      maximized: win.isMaximized(),
    };
    writeFileAtomic(WINDOW_STATE_FILE, JSON.stringify(state, null, 2));
  } catch {
    // Ignore window state write failures
  }
}

function extractRushFileArg(argv) {
  for (const arg of argv.slice(1)) {
    if (typeof arg !== 'string') continue;
    const lower = arg.toLowerCase();
    if (
      (lower.endsWith('.rush') || lower.endsWith('.apkg') || lower.endsWith('.rushfile') || lower.endsWith('.apkj')) &&
      fs.existsSync(arg)
    ) {
      return arg;
    }
  }
  return null;
}

function sendExternalFileToRenderer(filePath) {
  if (!filePath || !mainWindow || mainWindow.isDestroyed()) return;
  try {
    const bytes = fs.readFileSync(filePath);
    mainWindow.webContents.send('rush:external-file-open', {
      fileName: path.basename(filePath),
      bytes: new Uint8Array(bytes),
    });
  } catch {
    // Ignore unreadable file
  }
}

function createApplicationMenu() {
  const template = [
    {
      label: 'File',
      submenu: [
        { role: 'quit' },
      ],
    },
    {
      label: 'Edit',
      submenu: [
        { role: 'undo' },
        { role: 'redo' },
        { type: 'separator' },
        { role: 'cut' },
        { role: 'copy' },
        { role: 'paste' },
        { role: 'selectAll' },
      ],
    },
    {
      label: 'View',
      submenu: [
        { role: 'reload' },
        { role: 'toggleDevTools' },
        { type: 'separator' },
        { role: 'resetZoom' },
        { role: 'zoomIn' },
        { role: 'zoomOut' },
        { type: 'separator' },
        { role: 'togglefullscreen' },
      ],
    },
    {
      label: 'Window',
      submenu: [
        { role: 'minimize' },
        { role: 'close' },
      ],
    },
    {
      label: 'Help',
      submenu: [
        {
          label: 'Check for Updates...',
          click: () => {
            if (mainWindow && !mainWindow.isDestroyed()) {
              mainWindow.webContents.send('rush:navigate-settings-updates');
            }
            runUpdateCheck();
          },
        },
        {
          label: 'GitHub Releases',
          click: () => {
            shell.openExternal(GITHUB_RELEASES_URL);
          },
        },
      ],
    },
  ];
  Menu.setApplicationMenu(Menu.buildFromTemplate(template));
}

function createMainWindow() {
  ensureDirs();
  const state = readWindowState();
  const preferredIcon = process.platform === 'win32' ? 'icon.ico' : 'icon.png';
  const candidateIconPath = path.join(__dirname, preferredIcon);
  const iconPath = fs.existsSync(candidateIconPath)
    ? candidateIconPath
    : path.join(__dirname, 'icon.png');

  mainWindow = new BrowserWindow({
    width: state.width,
    height: state.height,
    x: state.x,
    y: state.y,
    minWidth: 920,
    minHeight: 640,
    backgroundColor: '#050608',
    title: 'RUSH — Flashcards & Deck Notes',
    icon: fs.existsSync(iconPath) ? iconPath : undefined,
    webPreferences: {
      preload: path.join(__dirname, 'preload.cjs'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
    },
  });

  if (state.maximized) {
    mainWindow.maximize();
  }

  mainWindow.on('close', () => saveWindowState(mainWindow));
  mainWindow.webContents.setWindowOpenHandler(({ url }) => {
    if (url.startsWith('https://') || url.startsWith('http://')) {
      shell.openExternal(url);
    }
    return { action: 'deny' };
  });

  const devUrl = process.env.RUSH_DEV_URL;
  if (devUrl) {
    mainWindow.loadURL(devUrl);
  } else {
    const distIndex = path.join(__dirname, '..', 'dist', 'index.html');
    mainWindow.loadFile(distIndex);
  }

  mainWindow.webContents.on('did-finish-load', () => {
    if (pendingExternalFilePath) {
      const target = pendingExternalFilePath;
      pendingExternalFilePath = null;
      sendExternalFileToRenderer(target);
    }
    if (mainWindow && !mainWindow.isDestroyed()) {
      mainWindow.webContents.send('rush:update-status', { ...updateState });
    }
    if (!updateCheckScheduled && app.isPackaged && process.platform === 'win32' && !IS_PORTABLE_BUILD && autoUpdater) {
      updateCheckScheduled = true;
      setTimeout(() => {
        runUpdateCheck().catch(() => {});
      }, 8000);
    }
  });
}

// Single-instance lock so double-clicking .rush files routes to the open window
const gotLock = app.requestSingleInstanceLock();
if (!gotLock) {
  app.quit();
} else {
  app.on('second-instance', (_event, argv) => {
    if (mainWindow) {
      if (mainWindow.isMinimized()) mainWindow.restore();
      mainWindow.focus();
      const fileArg = extractRushFileArg(argv);
      if (fileArg) sendExternalFileToRenderer(fileArg);
    }
  });

  app.whenReady().then(() => {
    ensureDirs();
    createApplicationMenu();
    configureAutoUpdater();

    // IPC handlers: atomic persistent collection & attachment storage in %APPDATA%\RUSH\
    ipcMain.handle('rush:read-collection', async () => {
      try {
        if (!fs.existsSync(COLLECTION_FILE)) return null;
        return fs.readFileSync(COLLECTION_FILE, 'utf-8');
      } catch {
        return null;
      }
    });

    ipcMain.handle('rush:write-collection', async (_e, json) => {
      try {
        ensureDirs();
        writeFileAtomic(COLLECTION_FILE, String(json));
        return true;
      } catch {
        return false;
      }
    });

    ipcMain.handle('rush:read-attachment', async (_e, fileName) => {
      const safe = sanitizeFileName(fileName);
      if (!safe) return null;
      const dataPath = path.join(ATTACHMENTS_DIR, safe);
      const metaPath = `${dataPath}.meta.json`;
      try {
        if (!fs.existsSync(dataPath)) return null;
        const buf = fs.readFileSync(dataPath);
        let meta = { displayName: safe, mimeType: 'application/octet-stream' };
        if (fs.existsSync(metaPath)) {
          meta = { ...meta, ...JSON.parse(fs.readFileSync(metaPath, 'utf-8')) };
        }
        return {
          fileName: safe,
          displayName: meta.displayName,
          mimeType: meta.mimeType,
          bytes: new Uint8Array(buf),
        };
      } catch {
        return null;
      }
    });

    ipcMain.handle('rush:write-attachment', async (_e, record) => {
      const safe = sanitizeFileName(record?.fileName);
      if (!safe || !record?.bytes) return false;
      const dataPath = path.join(ATTACHMENTS_DIR, safe);
      const metaPath = `${dataPath}.meta.json`;
      try {
        ensureDirs();
        writeFileAtomic(dataPath, Buffer.from(record.bytes));
        writeFileAtomic(
          metaPath,
          JSON.stringify({
            displayName: record.displayName || safe,
            mimeType: record.mimeType || 'application/octet-stream',
          }),
        );
        return true;
      } catch {
        return false;
      }
    });

    ipcMain.handle('rush:delete-attachment', async (_e, fileName) => {
      const safe = sanitizeFileName(fileName);
      if (!safe) return false;
      const dataPath = path.join(ATTACHMENTS_DIR, safe);
      const metaPath = `${dataPath}.meta.json`;
      try {
        if (fs.existsSync(dataPath)) fs.unlinkSync(dataPath);
        if (fs.existsSync(metaPath)) fs.unlinkSync(metaPath);
        return true;
      } catch {
        return false;
      }
    });

    ipcMain.handle('rush:save-file-dialog', async (_e, opts) => {
      const result = await dialog.showSaveDialog(mainWindow, {
        defaultPath: opts?.defaultName || 'RUSH.rush',
        filters: opts?.filters || [{ name: 'All Files', extensions: ['*'] }],
      });
      if (result.canceled || !result.filePath) return { canceled: true };
      writeFileAtomic(result.filePath, Buffer.from(opts.bytes));
      return { canceled: false, filePath: result.filePath };
    });

    ipcMain.handle('rush:open-file-dialog', async (_e, opts) => {
      const result = await dialog.showOpenDialog(mainWindow, {
        properties: ['openFile'],
        filters: opts?.filters || [{ name: 'RUSH Archives', extensions: ['rush', 'apkg', 'rushfile', 'apkj'] }],
      });
      if (result.canceled || !result.filePaths?.[0]) return { canceled: true };
      const chosen = result.filePaths[0];
      const buf = fs.readFileSync(chosen);
      return { canceled: false, fileName: path.basename(chosen), bytes: new Uint8Array(buf) };
    });

    // IPC handlers: GitHub differential auto-updater
    ipcMain.handle('rush:get-app-version', async () => app.getVersion());

    ipcMain.handle('rush:update-get-state', async () => ({
      ...updateState,
      currentVersion: app.getVersion(),
      supportsInAppInstall: Boolean(
        autoUpdater && app.isPackaged && process.platform === 'win32' && !IS_PORTABLE_BUILD,
      ),
    }));

    ipcMain.handle('rush:update-check', async () => runUpdateCheck());

    ipcMain.handle('rush:update-download', async () => {
      if (!autoUpdater || !app.isPackaged || process.platform !== 'win32' || IS_PORTABLE_BUILD) {
        return broadcastUpdateState({
          error: 'In-app differential updates require the installed RUSH Windows desktop app.',
        });
      }
      try {
        await autoUpdater.downloadUpdate();
        return { ...updateState };
      } catch (err) {
        return broadcastUpdateState({
          status: 'error',
          error: err instanceof Error ? err.message : 'Failed to download update.',
        });
      }
    });

    ipcMain.handle('rush:update-install', async () => {
      if (!autoUpdater || updateState.status !== 'downloaded') return false;
      saveWindowState(mainWindow);
      setImmediate(() => {
        autoUpdater.quitAndInstall(false, true);
      });
      return true;
    });

    ipcMain.handle('rush:update-set-prerelease', async (_e, enabled) => {
      const next = Boolean(enabled);
      updateState.includePrereleases = next;
      if (autoUpdater) {
        autoUpdater.allowPrerelease = next;
      }
      return broadcastUpdateState({ includePrereleases: next });
    });

    ipcMain.handle('rush:update-open-releases', async (_e, url) => {
      const target =
        typeof url === 'string' && url.startsWith('https://github.com/')
          ? url
          : updateState.releaseUrl || GITHUB_RELEASES_URL;
      await shell.openExternal(target);
      return true;
    });

    pendingExternalFilePath = extractRushFileArg(process.argv);
    createMainWindow();

    app.on('activate', () => {
      if (BrowserWindow.getAllWindows().length === 0) createMainWindow();
    });
  });

  app.on('window-all-closed', () => {
    if (process.platform !== 'darwin') app.quit();
  });
}
