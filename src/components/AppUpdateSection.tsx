import React, { useState } from 'react';
import {
  CheckCircle2,
  ChevronDown,
  Download,
  ExternalLink,
  RefreshCw,
  RotateCw,
  AlertCircle,
} from 'lucide-react';
import {
  computeDeltaSavings,
  formatBytes,
  formatSpeed,
  GITHUB_RELEASES_URL,
  type AppUpdateSnapshot,
} from '../utils/appUpdater';

interface AppUpdateSectionProps {
  snapshot: AppUpdateSnapshot;
  onCheckForUpdates: () => void;
  onDownloadUpdate: () => void;
  onInstallUpdate: () => void;
  onTogglePrereleases: (enabled: boolean) => void;
  onOpenReleases: (url?: string) => void;
}

export function AppUpdateSection({
  snapshot,
  onCheckForUpdates,
  onDownloadUpdate,
  onInstallUpdate,
  onTogglePrereleases,
  onOpenReleases,
}: AppUpdateSectionProps) {
  const [notesExpanded, setNotesExpanded] = useState(false);

  const isChecking = snapshot.status === 'checking';
  const isDownloading = snapshot.status === 'downloading';
  const isAvailable = snapshot.status === 'available';
  const isDownloaded = snapshot.status === 'downloaded';
  const isUpToDate = snapshot.status === 'up-to-date';
  const isError = snapshot.status === 'error';

  const progress = snapshot.progress;
  const delta = progress
    ? computeDeltaSavings(progress.total, progress.fullInstallerBytes ?? snapshot.fullInstallerBytes)
    : null;

  const formattedChecked = snapshot.lastCheckedAt
    ? new Date(snapshot.lastCheckedAt).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
    : null;

  const formattedReleaseDate = snapshot.releaseDate
    ? (() => {
        const d = new Date(snapshot.releaseDate);
        return Number.isNaN(d.getTime()) ? null : d.toLocaleDateString();
      })()
    : null;

  return (
    <section className="rounded-2xl p-5 rush-card space-y-4">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="flex items-start gap-2.5 min-w-0">
          <Download className="w-5 h-5 shrink-0 mt-0.5" style={{ color: 'var(--rush-primary)' }} />
          <div className="min-w-0">
            <h2 className="text-base font-semibold">App Updates</h2>
            <p className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>
              Version {snapshot.currentVersion} · Downloads only changed blocks from GitHub Releases.
              {formattedChecked ? ` · Checked ${formattedChecked}` : ''}
            </p>
          </div>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          {isDownloaded ? (
            <button
              type="button"
              onClick={onInstallUpdate}
              className="min-h-[38px] inline-flex items-center gap-2 px-4 rounded-xl text-xs font-semibold cursor-pointer"
              style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
            >
              <RotateCw className="w-3.5 h-3.5" />
              <span>Restart & Install</span>
            </button>
          ) : isAvailable && snapshot.supportsInAppInstall ? (
            <button
              type="button"
              onClick={onDownloadUpdate}
              className="min-h-[38px] inline-flex items-center gap-2 px-4 rounded-xl text-xs font-semibold cursor-pointer"
              style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
            >
              <Download className="w-3.5 h-3.5" />
              <span>Download v{snapshot.availableVersion}</span>
            </button>
          ) : isAvailable ? (
            <button
              type="button"
              onClick={() => onOpenReleases(snapshot.releaseUrl)}
              className="min-h-[38px] inline-flex items-center gap-2 px-4 rounded-xl text-xs font-semibold cursor-pointer"
              style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
            >
              <ExternalLink className="w-3.5 h-3.5" />
              <span>View v{snapshot.availableVersion} on GitHub</span>
            </button>
          ) : null}

          <button
            type="button"
            disabled={isChecking || isDownloading}
            onClick={onCheckForUpdates}
            className="min-h-[38px] inline-flex items-center gap-1.5 px-3.5 rounded-xl text-xs font-medium border disabled:opacity-50 hover:opacity-85 transition-opacity cursor-pointer disabled:cursor-default"
            style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
          >
            <RefreshCw className={`w-3.5 h-3.5 ${isChecking ? 'animate-spin' : ''}`} />
            <span>{isChecking ? 'Checking…' : 'Check for Updates'}</span>
          </button>
        </div>
      </div>

      {/* Status feedback */}
      {isUpToDate && (
        <div
          className="flex items-center gap-2 rounded-xl px-3.5 py-2.5 text-xs border"
          style={{ borderColor: 'rgba(22, 163, 74, 0.35)', backgroundColor: 'rgba(22, 163, 74, 0.1)' }}
        >
          <CheckCircle2 className="w-4 h-4 text-emerald-500 shrink-0" />
          <span>You are on the latest version (v{snapshot.currentVersion}).</span>
        </div>
      )}

      {isAvailable && (
        <div
          className="rounded-xl px-3.5 py-3 text-xs border space-y-2"
          style={{ borderColor: 'var(--rush-border-strong)', backgroundColor: 'var(--rush-surface-2)' }}
        >
          <div className="flex flex-wrap items-center justify-between gap-2">
            <span className="font-semibold text-sm" style={{ color: 'var(--rush-on-surface)' }}>
              Update available: v{snapshot.availableVersion}
            </span>
            <span className="tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
              {[
                formattedReleaseDate,
                snapshot.fullInstallerBytes ? `Full installer: ${formatBytes(snapshot.fullInstallerBytes)}` : null,
              ]
                .filter(Boolean)
                .join(' · ')}
            </span>
          </div>
          {snapshot.supportsInAppInstall ? (
            <p style={{ color: 'var(--rush-on-muted)' }}>
              Clicking Download fetches only the changed parts of the Windows app instead of the entire installer.
            </p>
          ) : snapshot.isPortable ? (
            <p style={{ color: 'var(--rush-on-muted)' }}>
              Differential updates apply automatically to the installed Windows setup version. Open GitHub Releases to grab the latest portable build.
            </p>
          ) : (
            <p style={{ color: 'var(--rush-on-muted)' }}>
              In-app differential installation runs inside the installed RUSH Windows desktop app.
            </p>
          )}
        </div>
      )}

      {isDownloading && progress && (
        <div className="space-y-2 rounded-xl px-3.5 py-3 border" style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}>
          <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
            <span className="font-semibold">
              {delta?.isDifferential
                ? `Downloading differential patch (saves ${delta.savedPercent}%)`
                : 'Downloading update…'}
            </span>
            <span className="tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
              {Math.round(progress.percent)}% · {formatBytes(progress.transferred)} / {formatBytes(progress.total)} · {formatSpeed(progress.bytesPerSecond)}
            </span>
          </div>
          <div className="h-2 rounded-full overflow-hidden" style={{ backgroundColor: 'var(--rush-surface)' }}>
            <div
              className="h-full rounded-full transition-all duration-150"
              style={{
                width: `${Math.max(2, Math.round(progress.percent))}%`,
                backgroundColor: 'var(--rush-primary)',
              }}
            />
          </div>
        </div>
      )}

      {isDownloaded && (
        <div
          className="flex flex-wrap items-center justify-between gap-2 rounded-xl px-3.5 py-2.5 text-xs border"
          style={{ borderColor: 'rgba(22, 163, 74, 0.45)', backgroundColor: 'rgba(22, 163, 74, 0.12)' }}
        >
          <div className="flex items-center gap-2">
            <CheckCircle2 className="w-4 h-4 text-emerald-500 shrink-0" />
            <span>
              v{snapshot.availableVersion} is ready. Restart to finish updating (or it will install automatically when you quit).
            </span>
          </div>
        </div>
      )}

      {isError && snapshot.error && (
        <div
          className="flex items-start gap-2 rounded-xl px-3.5 py-2.5 text-xs border"
          style={{ borderColor: 'rgba(220, 38, 38, 0.35)', backgroundColor: 'rgba(220, 38, 38, 0.1)' }}
        >
          <AlertCircle className="w-4 h-4 text-red-500 shrink-0 mt-0.5" />
          <span className="break-words">{snapshot.error}</span>
        </div>
      )}

      {/* Expandable release notes */}
      {snapshot.releaseNotes && (
        <div>
          <button
            type="button"
            onClick={() => setNotesExpanded((v) => !v)}
            aria-expanded={notesExpanded}
            className="inline-flex items-center gap-1.5 text-xs font-medium hover:opacity-80 cursor-pointer"
            style={{ color: 'var(--rush-on-muted)' }}
          >
            <ChevronDown
              className={`w-3.5 h-3.5 transition-transform duration-200 ${notesExpanded ? 'rotate-180' : ''}`}
            />
            <span>{notesExpanded ? 'Hide release notes' : 'Show release notes'}</span>
          </button>
          {notesExpanded && (
            <pre
              className="mt-2 p-3 rounded-xl border text-xs whitespace-pre-wrap font-sans leading-relaxed max-h-48 overflow-y-auto"
              style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
            >
              {snapshot.releaseNotes}
            </pre>
          )}
        </div>
      )}

      {/* Channel & Releases link */}
      <div className="pt-2 border-t flex flex-wrap items-center justify-between gap-3 text-xs" style={{ borderColor: 'var(--rush-border)' }}>
        <label className="inline-flex items-center gap-2 cursor-pointer select-none">
          <input
            type="checkbox"
            checked={snapshot.includePrereleases}
            onChange={(e) => onTogglePrereleases(e.target.checked)}
            className="rounded accent-current"
          />
          <span style={{ color: 'var(--rush-on-muted)' }}>Include pre-release builds</span>
        </label>

        <button
          type="button"
          onClick={() => onOpenReleases(snapshot.releaseUrl || GITHUB_RELEASES_URL)}
          className="inline-flex items-center gap-1 hover:opacity-80 cursor-pointer"
          style={{ color: 'var(--rush-on-muted)' }}
        >
          <span>GitHub Releases</span>
          <ExternalLink className="w-3 h-3" />
        </button>
      </div>
    </section>
  );
}
