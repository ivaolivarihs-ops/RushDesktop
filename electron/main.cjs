const { app, BrowserWindow, dialog, ipcMain, Menu, shell } = require('electron');
const fs = require('fs');
const path = require('path');

const APP_DATA_DIR = path.join(app.getPath('userData'), 'rush-data');
const ATTACHMENTS_DIR = path.join(APP_DATA_DIR, 'attachments');
const COLLECTION_FILE = path.join(APP_DATA_DIR, 'collection.json');
const WINDOW_STATE_FILE = path.join(APP_DATA_DIR, 'window-state.json');

let mainWindow = null;
let pendingExternalFilePath = null;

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
