import {
  normalizeFsrsParameterSets,
  normalizeReviewType,
  type RushCollection,
} from '../types/rush';
import type { BinaryAttachmentRecord } from './rushfileEngine';

const COLLECTION_KEY = 'rush_web_collection_v1';
const DB_NAME = 'rush_attachments_db';
const DB_VERSION = 1;
const STORE_NAME = 'files';
const MAX_URL_CACHE = 24;

let dbPromise: Promise<IDBDatabase> | null = null;
const memoryFallback = new Map<string, BinaryAttachmentRecord>();
const objectUrlCache = new Map<string, string>();

function openDb(): Promise<IDBDatabase> {
  if (dbPromise) return dbPromise;
  dbPromise = new Promise((resolve, reject) => {
    if (typeof indexedDB === 'undefined') {
      reject(new Error('IndexedDB unavailable'));
      return;
    }
    const req = indexedDB.open(DB_NAME, DB_VERSION);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains(STORE_NAME)) {
        db.createObjectStore(STORE_NAME, { keyPath: 'fileName' });
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error ?? new Error('Failed to open IndexedDB'));
  });
  return dbPromise;
}

export async function saveAttachment(record: BinaryAttachmentRecord): Promise<void> {
  // Always keep a bounded copy in memory only if IndexedDB fails; prefer IndexedDB for 4GB RAM safety.
  try {
    const db = await openDb();
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, 'readwrite');
      tx.objectStore(STORE_NAME).put({
        fileName: record.fileName,
        displayName: record.displayName,
        mimeType: record.mimeType,
        bytes: record.bytes.slice().buffer,
      });
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error);
    });
  } catch {
    memoryFallback.set(record.fileName, record);
  }
}

export async function readAttachment(fileName: string): Promise<BinaryAttachmentRecord | null> {
  if (memoryFallback.has(fileName)) {
    return memoryFallback.get(fileName) ?? null;
  }
  try {
    const db = await openDb();
    const row = await new Promise<{
      fileName: string;
      displayName: string;
      mimeType: string;
      bytes: ArrayBuffer;
    } | null>((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, 'readonly');
      const req = tx.objectStore(STORE_NAME).get(fileName);
      req.onsuccess = () => resolve((req.result as typeof row) ?? null);
      req.onerror = () => reject(req.error);
    });
    if (!row) return null;
    return {
      fileName: row.fileName,
      displayName: row.displayName,
      mimeType: row.mimeType,
      bytes: new Uint8Array(row.bytes),
    };
  } catch {
    return memoryFallback.get(fileName) ?? null;
  }
}

export async function deleteAttachment(fileName: string): Promise<void> {
  const existingUrl = objectUrlCache.get(fileName);
  if (existingUrl) {
    URL.revokeObjectURL(existingUrl);
    objectUrlCache.delete(fileName);
  }
  memoryFallback.delete(fileName);
  try {
    const db = await openDb();
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, 'readwrite');
      tx.objectStore(STORE_NAME).delete(fileName);
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error);
    });
  } catch {
    // Ignore storage errors
  }
}

/**
 * Bounded LRU object URL cache so opening PDFs and images on 4GB RAM devices
 * does not leak blob memory over long study sessions.
 */
export async function getAttachmentObjectUrl(fileName: string): Promise<string | null> {
  const cached = objectUrlCache.get(fileName);
  if (cached) {
    // Refresh LRU order
    objectUrlCache.delete(fileName);
    objectUrlCache.set(fileName, cached);
    return cached;
  }
  const record = await readAttachment(fileName);
  if (!record) return null;
  const copy = new Uint8Array(record.bytes.byteLength);
  copy.set(record.bytes);
  const blob = new Blob([copy.buffer], { type: record.mimeType || 'application/octet-stream' });
  const url = URL.createObjectURL(blob);
  objectUrlCache.set(fileName, url);

  if (objectUrlCache.size > MAX_URL_CACHE) {
    const oldestKey = objectUrlCache.keys().next().value;
    if (oldestKey) {
      const oldestUrl = objectUrlCache.get(oldestKey);
      if (oldestUrl) URL.revokeObjectURL(oldestUrl);
      objectUrlCache.delete(oldestKey);
    }
  }
  return url;
}

export function loadCollectionFromStorage(): RushCollection | null {
  try {
    const raw = localStorage.getItem(COLLECTION_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as RushCollection;
    if (!parsed || !Array.isArray(parsed.decks) || !Array.isArray(parsed.cards)) {
      return null;
    }
    const normalizedHistory = Array.isArray(parsed.reviewHistory)
      ? parsed.reviewHistory.map((h) =>
          h && typeof h.reviewType === 'string'
            ? { ...h, reviewType: normalizeReviewType(h.reviewType) }
            : h,
        )
      : [];
    return {
      ...parsed,
      reviewHistory: normalizedHistory,
      fsrsParameterSets: normalizeFsrsParameterSets(parsed.fsrsParameterSets),
    };
  } catch {
    return null;
  }
}

export function saveCollectionToStorage(collection: RushCollection): void {
  try {
    localStorage.setItem(COLLECTION_KEY, JSON.stringify(collection));
  } catch {
    // Quota protection: fail silently rather than crashing active study session
  }
}

export function triggerFileDownload(bytes: Uint8Array | string, fileName: string, mimeType: string): void {
  let blob: Blob;
  if (typeof bytes === 'string') {
    blob = new Blob([bytes], { type: mimeType });
  } else {
    const copy = new Uint8Array(bytes.byteLength);
    copy.set(bytes);
    blob = new Blob([copy.buffer], { type: mimeType });
  }
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = fileName;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 4000);
}
