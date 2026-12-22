/**
 * Google Drive REST v3 client matching Android's exact folder hierarchy & sync contract:
 *   - Root folder:    `RUSH`
 *   - Sync folder:    `RUSH/Sync`    -> `rush_sync_latest.rush` (atomic staged upload, NO .rushmeta.json sidecar!)
 *   - Backups folder: `RUSH/Backups` -> `HH-mm-ss_DD-MM-YYYY RUSH Backup.rush`
 *
 * Keeps Android and Windows Desktop completely compatible inside the same Google Drive folder.
 */

export const RUSH_ROOT_FOLDER_NAME = 'RUSH';
export const RUSH_SYNC_FOLDER_NAME = 'Sync';
export const RUSH_BACKUPS_FOLDER_NAME = 'Backups';
export const ROLLING_SYNC_FILENAME = 'rush_sync_latest.rush';
export const LEGACY_ROLLING_SYNC_FILENAME = 'rush_sync_latest.apkg';

const DRIVE_API_BASE = 'https://www.googleapis.com/drive/v3';
const DRIVE_UPLOAD_BASE = 'https://www.googleapis.com/upload/drive/v3';
const FOLDER_MIME = 'application/vnd.google-apps.folder';

export type DriveFolderRole = 'LEGACY' | 'SYNC' | 'BACKUPS';

export interface DriveFolderInfo {
  id: string;
  name: string;
  canEdit: boolean;
}

export interface DriveFolderHierarchy {
  rootFolder: DriveFolderInfo;
  syncFolder: DriveFolderInfo;
  backupsFolder: DriveFolderInfo;
}

export interface DriveBackupFile {
  id: string;
  name: string;
  type: 'RUSH' | 'APKG';
  sizeBytes: number;
  modifiedAtMs: number;
  md5Checksum?: string | null;
  folderRole: DriveFolderRole;
  parentIds: string[];
}

export class DriveClientError extends Error {
  readonly status: number;
  constructor(message: string, status = 0) {
    super(message);
    this.name = 'DriveClientError';
    this.status = status;
  }
}

/**
 * Parses a Google Drive folder URL or raw folder ID (matches Android `GoogleDriveLinkParser`).
 */
export function parseGoogleDriveFolderId(input: string): string | null {
  const trimmed = input.trim();
  if (!trimmed) return null;
  const folderMatch = trimmed.match(/\/folders\/([a-zA-Z0-9_-]{10,})/);
  if (folderMatch) return folderMatch[1];
  const idParamMatch = trimmed.match(/[?&]id=([a-zA-Z0-9_-]{10,})/);
  if (idParamMatch) return idParamMatch[1];
  if (/^[a-zA-Z0-9_-]{10,}$/.test(trimmed)) return trimmed;
  return null;
}

/**
 * Manual backup filename matching Android `GoogleDriveBackupCoordinator.buildManualBackupFilename`:
 * `HH-mm-ss_DD-MM-YYYY RUSH Backup.rush` (24-hour local time).
 */
export function buildManualBackupFilename(
  nowMs = Date.now(),
  existingNames: Set<string> = new Set(),
  extension = 'rush',
): string {
  const d = new Date(nowMs);
  const pad = (n: number) => String(n).padStart(2, '0');
  const stamp = `${pad(d.getHours())}-${pad(d.getMinutes())}-${pad(d.getSeconds())}_${pad(d.getDate())}-${pad(d.getMonth() + 1)}-${d.getFullYear()}`;
  const ext = extension.trim().replace(/^\./, '') || 'rush';
  const baseName = `${stamp} RUSH Backup.${ext}`;
  if (!existingNames.has(baseName)) return baseName;
  let counter = 2;
  while (existingNames.has(`${stamp} RUSH Backup (${counter}).${ext}`)) {
    counter++;
  }
  return `${stamp} RUSH Backup (${counter}).${ext}`;
}

export function isAutoSyncFilename(name: string): boolean {
  const lower = name.toLowerCase();
  return lower === ROLLING_SYNC_FILENAME.toLowerCase() || lower === LEGACY_ROLLING_SYNC_FILENAME.toLowerCase();
}

export function isManualBackupFilename(name: string): boolean {
  const lower = name.toLowerCase();
  return (
    lower.includes(' rush backup') ||
    lower.endsWith(' rush.rush') ||
    lower.endsWith(' rush.apkg') ||
    lower.startsWith('rush_backup_')
  );
}

async function driveJsonFetch<T>(url: string, accessToken: string, init?: RequestInit): Promise<T> {
  const headers = new Headers(init?.headers);
  headers.set('Authorization', `Bearer ${accessToken}`);
  const res = await fetch(url, { ...init, headers });
  if (!res.ok) {
    let msg = `Google Drive request failed (HTTP ${res.status})`;
    if (res.status === 401) msg = 'Google Drive authorization expired. Please reconnect.';
    if (res.status === 403) msg = 'Permission denied for this Google Drive folder.';
    if (res.status === 404) msg = 'Google Drive folder or file not found.';
    try {
      const errBody = (await res.json()) as { error?: { message?: string } };
      if (errBody?.error?.message) msg = errBody.error.message;
    } catch {
      // Ignore JSON parse error on error response
    }
    throw new DriveClientError(msg, res.status);
  }
  return (await res.json()) as T;
}

export async function verifyDriveFolder(folderId: string, accessToken: string): Promise<DriveFolderInfo> {
  const url = `${DRIVE_API_BASE}/files/${encodeURIComponent(folderId)}?fields=id,name,mimeType,trashed,capabilities(canAddChildren)&supportsAllDrives=true`;
  const data = await driveJsonFetch<{
    id?: string;
    name?: string;
    mimeType?: string;
    trashed?: boolean;
    capabilities?: { canAddChildren?: boolean };
  }>(url, accessToken);
  if (data.trashed) throw new DriveClientError('This Google Drive folder is in the Trash.', 404);
  if (data.mimeType !== FOLDER_MIME) {
    throw new DriveClientError('The pasted link does not point to a Google Drive folder.', 400);
  }
  return {
    id: data.id || folderId,
    name: data.name || 'RUSH Backups',
    canEdit: data.capabilities?.canAddChildren ?? true,
  };
}

export async function findOrCreateDriveFolder(
  name: string,
  parentFolderId: string | null,
  accessToken: string,
): Promise<DriveFolderInfo> {
  const escapedName = name.replace(/\\/g, '\\\\').replace(/'/g, "\\'");
  const parentClause = parentFolderId ? `'${parentFolderId}' in parents` : `'root' in parents`;
  const query = `mimeType = '${FOLDER_MIME}' and name = '${escapedName}' and ${parentClause} and trashed = false`;
  const searchUrl =
    `${DRIVE_API_BASE}/files?q=${encodeURIComponent(query)}` +
    `&fields=${encodeURIComponent('files(id,name,createdTime,capabilities(canAddChildren))')}` +
    `&orderBy=createdTime&pageSize=20&supportsAllDrives=true&includeItemsFromAllDrives=true`;

  const search = await driveJsonFetch<{
    files?: { id?: string; name?: string; capabilities?: { canAddChildren?: boolean } }[];
  }>(searchUrl, accessToken);

  const list = search.files ?? [];
  const editable = list.find((f) => f.capabilities?.canAddChildren !== false) ?? list[0];
  if (editable?.id) {
    return {
      id: editable.id,
      name: editable.name || name,
      canEdit: editable.capabilities?.canAddChildren ?? true,
    };
  }

  const created = await driveJsonFetch<{
    id?: string;
    name?: string;
    capabilities?: { canAddChildren?: boolean };
  }>(`${DRIVE_API_BASE}/files?fields=id,name,capabilities(canAddChildren)&supportsAllDrives=true`, accessToken, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json; charset=UTF-8' },
    body: JSON.stringify({
      name,
      mimeType: FOLDER_MIME,
      ...(parentFolderId ? { parents: [parentFolderId] } : {}),
    }),
  });
  if (!created.id) {
    throw new DriveClientError(`Google Drive did not return an ID for folder '${name}'.`);
  }
  return {
    id: created.id,
    name: created.name || name,
    canEdit: created.capabilities?.canAddChildren ?? true,
  };
}

/**
 * Ensures the exact `RUSH/Sync` and `RUSH/Backups` folder hierarchy shared with Android.
 */
export async function ensureRushDriveHierarchy(
  parentBaseFolderId: string | null,
  accessToken: string,
): Promise<DriveFolderHierarchy> {
  let rootFolder: DriveFolderInfo;
  if (parentBaseFolderId) {
    const baseInfo = await verifyDriveFolder(parentBaseFolderId, accessToken);
    rootFolder =
      baseInfo.name.trim().toLowerCase() === RUSH_ROOT_FOLDER_NAME.toLowerCase()
        ? baseInfo
        : await findOrCreateDriveFolder(RUSH_ROOT_FOLDER_NAME, baseInfo.id, accessToken);
  } else {
    rootFolder = await findOrCreateDriveFolder(RUSH_ROOT_FOLDER_NAME, null, accessToken);
  }
  const syncFolder = await findOrCreateDriveFolder(RUSH_SYNC_FOLDER_NAME, rootFolder.id, accessToken);
  const backupsFolder = await findOrCreateDriveFolder(RUSH_BACKUPS_FOLDER_NAME, rootFolder.id, accessToken);
  return { rootFolder, syncFolder, backupsFolder };
}

export async function listDriveBackupFiles(
  folderId: string,
  accessToken: string,
  folderRole: DriveFolderRole,
): Promise<DriveBackupFile[]> {
  const query = `'${folderId}' in parents and trashed = false`;
  const url =
    `${DRIVE_API_BASE}/files?q=${encodeURIComponent(query)}` +
    `&fields=${encodeURIComponent('files(id,name,mimeType,size,modifiedTime,md5Checksum,parents)')}` +
    `&orderBy=${encodeURIComponent('modifiedTime desc')}&pageSize=100&supportsAllDrives=true&includeItemsFromAllDrives=true`;
  const data = await driveJsonFetch<{
    files?: {
      id?: string;
      name?: string;
      size?: string;
      modifiedTime?: string;
      md5Checksum?: string;
      parents?: string[];
    }[];
  }>(url, accessToken);

  const out: DriveBackupFile[] = [];
  for (const f of data.files ?? []) {
    if (!f.id || !f.name) continue;
    const lower = f.name.toLowerCase();
    if (lower.startsWith('.rush_sync_staging_')) continue;
    const type =
      lower.endsWith('.rush') || lower.endsWith('.apkj')
        ? 'RUSH'
        : lower.endsWith('.apkg')
          ? 'APKG'
          : null;
    if (!type) continue;
    out.push({
      id: f.id,
      name: f.name,
      type,
      sizeBytes: Number(f.size ?? 0),
      modifiedAtMs: f.modifiedTime ? Date.parse(f.modifiedTime) || 0 : 0,
      md5Checksum: f.md5Checksum ?? null,
      folderRole,
      parentIds: f.parents ?? [],
    });
  }
  return out;
}

export async function downloadDriveFileBytes(fileId: string, accessToken: string): Promise<Uint8Array> {
  const url = `${DRIVE_API_BASE}/files/${encodeURIComponent(fileId)}?alt=media&supportsAllDrives=true`;
  const res = await fetch(url, {
    headers: { Authorization: `Bearer ${accessToken}` },
  });
  if (!res.ok) {
    throw new DriveClientError(`Failed to download file from Google Drive (HTTP ${res.status}).`, res.status);
  }
  return new Uint8Array(await res.arrayBuffer());
}

/**
 * Uploads a `.rush` archive atomically using Android's staged upload protocol:
 * 1. Creates hidden staging temp `.rush_sync_staging_<ts>.tmp` inside `RUSH/Sync`
 * 2. Verifies uploaded byte size matches local archive size
 * 3. Promotes/updates `rush_sync_latest.rush` via Drive multipart PATCH (or rename if creating)
 * 4. Cleans up temp staging file safely
 */
export async function uploadStagedRushSync(params: {
  syncFolderId: string;
  existingSyncFileId: string | null;
  bytes: Uint8Array;
  accessToken: string;
  onStage?: (stage: 'STAGING_UPLOADED' | 'VERIFIED' | 'PROMOTED', stagingFileId?: string | null) => void;
}): Promise<{ fileId: string; sizeBytes: number; md5Checksum: string | null }> {
  const { syncFolderId, existingSyncFileId, bytes, accessToken, onStage } = params;
  const stagingName = `.rush_sync_staging_${Date.now()}.tmp`;

  const uploadMultipart = async (
    targetUrl: string,
    method: 'POST' | 'PATCH',
    metadata: Record<string, unknown>,
  ) => {
    const boundary = `rush_boundary_${Date.now().toString(16)}`;
    const metaPart = new TextEncoder().encode(
      `--${boundary}\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n${JSON.stringify(metadata)}\r\n--${boundary}\r\nContent-Type: application/octet-stream\r\n\r\n`,
    );
    const endPart = new TextEncoder().encode(`\r\n--${boundary}--`);
    const body = new Uint8Array(metaPart.byteLength + bytes.byteLength + endPart.byteLength);
    body.set(metaPart, 0);
    body.set(bytes, metaPart.byteLength);
    body.set(endPart, metaPart.byteLength + bytes.byteLength);

    return driveJsonFetch<{ id: string; size?: string; md5Checksum?: string }>(targetUrl, accessToken, {
      method,
      headers: { 'Content-Type': `multipart/related; boundary=${boundary}` },
      body,
    });
  };

  // Step 1: Upload staging temp inside RUSH/Sync
  const staged = await uploadMultipart(
    `${DRIVE_UPLOAD_BASE}/files?uploadType=multipart&fields=id,size,md5Checksum&supportsAllDrives=true`,
    'POST',
    { name: stagingName, parents: [syncFolderId], mimeType: 'application/octet-stream' },
  );
  onStage?.('STAGING_UPLOADED', staged.id);

  // Step 2: Verify uploaded size matches local archive bytes
  const uploadedSize = Number(staged.size ?? 0);
  if (uploadedSize !== bytes.byteLength) {
    await deleteDriveFileQuietly(staged.id, accessToken);
    throw new DriveClientError(
      `Staged upload size mismatch (expected ${bytes.byteLength} bytes, got ${uploadedSize}). Safe retry ready.`,
    );
  }
  onStage?.('VERIFIED', staged.id);

  // Step 3: Promote atomically to `rush_sync_latest.rush`
  let finalFileId = existingSyncFileId;
  if (existingSyncFileId) {
    try {
      const updated = await uploadMultipart(
        `${DRIVE_UPLOAD_BASE}/files/${encodeURIComponent(existingSyncFileId)}?uploadType=multipart&fields=id,size,md5Checksum&supportsAllDrives=true`,
        'PATCH',
        { name: ROLLING_SYNC_FILENAME, mimeType: 'application/octet-stream' },
      );
      finalFileId = updated.id;
      await deleteDriveFileQuietly(staged.id, accessToken);
      onStage?.('PROMOTED', null);
      return {
        fileId: finalFileId,
        sizeBytes: Number(updated.size ?? bytes.byteLength),
        md5Checksum: updated.md5Checksum ?? null,
      };
    } catch {
      // Fallback: rename staged file to become the new canonical sync file
    }
  }

  const promoted = await driveJsonFetch<{ id: string; size?: string; md5Checksum?: string }>(
    `${DRIVE_API_BASE}/files/${encodeURIComponent(staged.id)}?fields=id,size,md5Checksum&supportsAllDrives=true`,
    accessToken,
    {
      method: 'PATCH',
      headers: { 'Content-Type': 'application/json; charset=UTF-8' },
      body: JSON.stringify({ name: ROLLING_SYNC_FILENAME }),
    },
  );
  onStage?.('PROMOTED', null);
  return {
    fileId: promoted.id,
    sizeBytes: Number(promoted.size ?? bytes.byteLength),
    md5Checksum: promoted.md5Checksum ?? null,
  };
}

export async function uploadManualBackupFile(params: {
  backupsFolderId: string;
  fileName: string;
  bytes: Uint8Array;
  accessToken: string;
}): Promise<{ fileId: string; sizeBytes: number }> {
  const { backupsFolderId, fileName, bytes, accessToken } = params;
  const boundary = `rush_backup_${Date.now().toString(16)}`;
  const metaPart = new TextEncoder().encode(
    `--${boundary}\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n${JSON.stringify({
      name: fileName,
      parents: [backupsFolderId],
      mimeType: 'application/octet-stream',
    })}\r\n--${boundary}\r\nContent-Type: application/octet-stream\r\n\r\n`,
  );
  const endPart = new TextEncoder().encode(`\r\n--${boundary}--`);
  const body = new Uint8Array(metaPart.byteLength + bytes.byteLength + endPart.byteLength);
  body.set(metaPart, 0);
  body.set(bytes, metaPart.byteLength);
  body.set(endPart, metaPart.byteLength + bytes.byteLength);

  const created = await driveJsonFetch<{ id: string; size?: string }>(
    `${DRIVE_UPLOAD_BASE}/files?uploadType=multipart&fields=id,size&supportsAllDrives=true`,
    accessToken,
    {
      method: 'POST',
      headers: { 'Content-Type': `multipart/related; boundary=${boundary}` },
      body,
    },
  );
  return { fileId: created.id, sizeBytes: Number(created.size ?? bytes.byteLength) };
}

export async function deleteDriveFileQuietly(fileId: string, accessToken: string): Promise<void> {
  try {
    await fetch(`${DRIVE_API_BASE}/files/${encodeURIComponent(fileId)}?supportsAllDrives=true`, {
      method: 'DELETE',
      headers: { Authorization: `Bearer ${accessToken}` },
    });
  } catch {
    // Non-fatal temp cleanup failure
  }
}
