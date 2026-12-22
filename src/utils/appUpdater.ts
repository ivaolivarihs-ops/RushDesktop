export const GITHUB_REPO_OWNER = 'ivaolivarihs-ops';
export const GITHUB_REPO_NAME = 'RushDesktop';
export const GITHUB_RELEASES_URL = `https://github.com/${GITHUB_REPO_OWNER}/${GITHUB_REPO_NAME}/releases`;
export const GITHUB_LATEST_RELEASE_API_URL = `https://api.github.com/repos/${GITHUB_REPO_OWNER}/${GITHUB_REPO_NAME}/releases/latest`;
export const GITHUB_RELEASES_API_URL = `https://api.github.com/repos/${GITHUB_REPO_OWNER}/${GITHUB_REPO_NAME}/releases?per_page=10`;

export type AppUpdateStatus =
  | 'idle'
  | 'checking'
  | 'available'
  | 'up-to-date'
  | 'downloading'
  | 'downloaded'
  | 'error'
  | 'unsupported';

export interface AppUpdateProgress {
  percent: number;
  transferred: number;
  total: number;
  bytesPerSecond: number;
  isDifferential: boolean;
  fullInstallerBytes: number | null;
}

export interface AppUpdateSnapshot {
  status: AppUpdateStatus;
  currentVersion: string;
  availableVersion: string | null;
  releaseDate: string | null;
  releaseNotes: string | null;
  releaseUrl: string;
  fullInstallerBytes: number | null;
  progress: AppUpdateProgress | null;
  error: string | null;
  lastCheckedAt: number | null;
  includePrereleases: boolean;
  isPortable: boolean;
  supportsInAppInstall: boolean;
}

export function createInitialUpdateSnapshot(currentVersion = '2.2.0'): AppUpdateSnapshot {
  return {
    status: 'idle',
    currentVersion,
    availableVersion: null,
    releaseDate: null,
    releaseNotes: null,
    releaseUrl: GITHUB_RELEASES_URL,
    fullInstallerBytes: null,
    progress: null,
    error: null,
    lastCheckedAt: null,
    includePrereleases: false,
    isPortable: false,
    supportsInAppInstall: false,
  };
}

interface ParsedSemver {
  core: [number, number, number];
  prerelease: string[];
}

function parseSemver(raw: string): ParsedSemver | null {
  const cleaned = String(raw || '').trim().replace(/^v/i, '');
  const match = cleaned.match(/^(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z.-]+))?(?:\+[0-9A-Za-z.-]+)?$/);
  if (!match) return null;
  return {
    core: [Number(match[1]), Number(match[2]), Number(match[3])],
    prerelease: match[4] ? match[4].split('.') : [],
  };
}

/**
 * Compares two semantic versions (ignoring optional leading `v`).
 * Returns `1` if `a > b`, `-1` if `a < b`, or `0` if equal/unparseable.
 */
export function compareSemver(a: string, b: string): -1 | 0 | 1 {
  const pa = parseSemver(a);
  const pb = parseSemver(b);
  if (!pa || !pb) return 0;

  for (let i = 0; i < 3; i++) {
    if (pa.core[i] > pb.core[i]) return 1;
    if (pa.core[i] < pb.core[i]) return -1;
  }

  // Stable > prerelease when core numbers match
  if (pa.prerelease.length === 0 && pb.prerelease.length > 0) return 1;
  if (pa.prerelease.length > 0 && pb.prerelease.length === 0) return -1;

  const len = Math.max(pa.prerelease.length, pb.prerelease.length);
  for (let i = 0; i < len; i++) {
    const idA = pa.prerelease[i];
    const idB = pb.prerelease[i];
    if (idA === undefined) return -1;
    if (idB === undefined) return 1;
    if (idA === idB) continue;

    const numA = /^\d+$/.test(idA);
    const numB = /^\d+$/.test(idB);
    if (numA && numB) {
      return Number(idA) > Number(idB) ? 1 : -1;
    }
    if (numA !== numB) {
      return numA ? -1 : 1;
    }
    return idA > idB ? 1 : -1;
  }
  return 0;
}

export function formatBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return '0 B';
  if (bytes < 1024) return `${Math.round(bytes)} B`;
  const kb = bytes / 1024;
  if (kb < 1024) return `${kb.toFixed(kb < 10 ? 1 : 0)} KB`;
  const mb = kb / 1024;
  if (mb < 1024) return `${mb.toFixed(mb < 10 ? 2 : 1)} MB`;
  const gb = mb / 1024;
  return `${gb.toFixed(2)} GB`;
}

export function formatSpeed(bytesPerSecond: number): string {
  if (!Number.isFinite(bytesPerSecond) || bytesPerSecond <= 0) return '0 KB/s';
  return `${formatBytes(bytesPerSecond)}/s`;
}

export function computeDeltaSavings(
  downloadTotalBytes: number,
  fullInstallerBytes: number | null | undefined,
): { isDifferential: boolean; savedBytes: number; savedPercent: number } {
  if (
    !fullInstallerBytes ||
    !Number.isFinite(fullInstallerBytes) ||
    !Number.isFinite(downloadTotalBytes) ||
    downloadTotalBytes <= 0 ||
    downloadTotalBytes >= fullInstallerBytes * 0.98
  ) {
    return { isDifferential: false, savedBytes: 0, savedPercent: 0 };
  }
  const savedBytes = Math.max(0, fullInstallerBytes - downloadTotalBytes);
  const savedPercent = Math.min(99, Math.max(1, Math.round((savedBytes / fullInstallerBytes) * 100)));
  return { isDifferential: true, savedBytes, savedPercent };
}

interface GitHubReleaseAsset {
  name?: string;
  size?: number;
}

interface GitHubReleaseItem {
  tag_name?: string;
  published_at?: string;
  body?: string;
  html_url?: string;
  prerelease?: boolean;
  draft?: boolean;
  assets?: GitHubReleaseAsset[];
}

export function parseGitHubReleasePayload(
  payload: unknown,
  currentVersion: string,
  includePrereleases = false,
): {
  hasUpdate: boolean;
  latestVersion: string | null;
  releaseDate: string | null;
  releaseNotes: string | null;
  releaseUrl: string;
  fullInstallerBytes: number | null;
  hasBlockmap: boolean;
} {
  const candidates: GitHubReleaseItem[] = Array.isArray(payload)
    ? (payload as GitHubReleaseItem[])
    : payload && typeof payload === 'object'
      ? [payload as GitHubReleaseItem]
      : [];

  const eligible = candidates.filter((r) => {
    if (!r || r.draft) return false;
    if (!includePrereleases && r.prerelease) return false;
    return typeof r.tag_name === 'string' && parseSemver(r.tag_name) !== null;
  });

  if (eligible.length === 0) {
    return {
      hasUpdate: false,
      latestVersion: null,
      releaseDate: null,
      releaseNotes: null,
      releaseUrl: GITHUB_RELEASES_URL,
      fullInstallerBytes: null,
      hasBlockmap: false,
    };
  }

  eligible.sort((a, b) => compareSemver(b.tag_name || '', a.tag_name || ''));
  const latest = eligible[0];
  const latestVersion = (latest.tag_name || '').trim().replace(/^v/i, '');
  const assets = Array.isArray(latest.assets) ? latest.assets : [];
  const setupAsset = assets.find(
    (a) => typeof a.name === 'string' && /^RUSH-Setup-.*-x64\.exe$/i.test(a.name),
  );
  const hasBlockmap = assets.some(
    (a) => typeof a.name === 'string' && /\.exe\.blockmap$/i.test(a.name),
  );

  return {
    hasUpdate: compareSemver(latestVersion, currentVersion) > 0,
    latestVersion,
    releaseDate: latest.published_at ?? null,
    releaseNotes: latest.body ? latest.body.trim() : null,
    releaseUrl: latest.html_url || GITHUB_RELEASES_URL,
    fullInstallerBytes: typeof setupAsset?.size === 'number' ? setupAsset.size : null,
    hasBlockmap,
  };
}
