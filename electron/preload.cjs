const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('rushDesktop', {
  isDesktop: true,
  platform: process.platform,
  appVersion: '2.2.0',
  readCollectionJson: () => ipcRenderer.invoke('rush:read-collection'),
  writeCollectionJson: (json) => ipcRenderer.invoke('rush:write-collection', json),
  readAttachmentBytes: (fileName) => ipcRenderer.invoke('rush:read-attachment', fileName),
  writeAttachmentBytes: (record) => ipcRenderer.invoke('rush:write-attachment', record),
  deleteAttachmentFile: (fileName) => ipcRenderer.invoke('rush:delete-attachment', fileName),
  saveFileDialog: (opts) => ipcRenderer.invoke('rush:save-file-dialog', opts),
  openFileDialog: (opts) => ipcRenderer.invoke('rush:open-file-dialog', opts),
  onExternalFileOpen: (handler) => {
    const listener = (_event, payload) => handler(payload);
    ipcRenderer.on('rush:external-file-open', listener);
    return () => ipcRenderer.removeListener('rush:external-file-open', listener);
  },
  getAppVersion: () => ipcRenderer.invoke('rush:get-app-version'),
  getUpdateState: () => ipcRenderer.invoke('rush:update-get-state'),
  checkForUpdates: () => ipcRenderer.invoke('rush:update-check'),
  downloadUpdate: () => ipcRenderer.invoke('rush:update-download'),
  installUpdate: () => ipcRenderer.invoke('rush:update-install'),
  setIncludePrereleases: (enabled) => ipcRenderer.invoke('rush:update-set-prerelease', Boolean(enabled)),
  openReleasesPage: (url) => ipcRenderer.invoke('rush:update-open-releases', url),
  onUpdateStatus: (handler) => {
    const listener = (_event, payload) => handler(payload);
    ipcRenderer.on('rush:update-status', listener);
    return () => ipcRenderer.removeListener('rush:update-status', listener);
  },
  onNavigateSettingsUpdates: (handler) => {
    const listener = () => handler();
    ipcRenderer.on('rush:navigate-settings-updates', listener);
    return () => ipcRenderer.removeListener('rush:navigate-settings-updates', listener);
  },
});
