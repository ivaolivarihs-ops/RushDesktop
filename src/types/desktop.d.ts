export interface RushDesktopBridge {
  isDesktop: boolean;
  platform: string;
  appVersion: string;
  readCollectionJson: () => Promise<string | null>;
  writeCollectionJson: (json: string) => Promise<boolean>;
  readAttachmentBytes: (fileName: string) => Promise<{
    fileName: string;
    displayName: string;
    mimeType: string;
    bytes: Uint8Array;
  } | null>;
  writeAttachmentBytes: (record: {
    fileName: string;
    displayName: string;
    mimeType: string;
    bytes: Uint8Array;
  }) => Promise<boolean>;
  deleteAttachmentFile: (fileName: string) => Promise<boolean>;
  saveFileDialog: (opts: {
    defaultName: string;
    bytes: Uint8Array;
    filters?: { name: string; extensions: string[] }[];
  }) => Promise<{ canceled: boolean; filePath?: string }>;
  openFileDialog: (opts?: {
    filters?: { name: string; extensions: string[] }[];
  }) => Promise<{ canceled: boolean; fileName?: string; bytes?: Uint8Array }>;
  onExternalFileOpen: (handler: (file: { fileName: string; bytes: Uint8Array }) => void) => () => void;
}

declare global {
  interface Window {
    rushDesktop?: RushDesktopBridge;
  }
}

export {};
