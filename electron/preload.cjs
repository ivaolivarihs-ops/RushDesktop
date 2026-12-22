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
});
