import { describe, it } from 'node:test';
import assert from 'node:assert/strict';
import {
  compareSemver,
  computeDeltaSavings,
  formatBytes,
  formatSpeed,
  parseGitHubReleasePayload,
} from './appUpdater';

describe('appUpdater helpers', () => {
  it('compares semantic versions including leading v and prereleases', () => {
    assert.equal(compareSemver('2.2.1', '2.2.0'), 1);
    assert.equal(compareSemver('v2.3.0', '2.2.9'), 1);
    assert.equal(compareSemver('2.2.0', 'v2.2.0'), 0);
    assert.equal(compareSemver('2.2.0-beta.1', '2.2.0'), -1);
    assert.equal(compareSemver('2.2.0-beta.2', '2.2.0-beta.1'), 1);
    assert.equal(compareSemver('2.1.9', '2.2.0'), -1);
  });

  it('formats sizes, transfer speeds, and differential download savings', () => {
    assert.equal(formatBytes(0), '0 B');
    assert.equal(formatBytes(512), '512 B');
    assert.equal(formatBytes(2048), '2.0 KB');
    assert.equal(formatBytes(3.5 * 1024 * 1024), '3.50 MB');
    assert.equal(formatSpeed(2 * 1024 * 1024), '2.00 MB/s');

    const delta = computeDeltaSavings(4 * 1024 * 1024, 100 * 1024 * 1024);
    assert.equal(delta.isDifferential, true);
    assert.equal(delta.savedPercent, 96);

    const full = computeDeltaSavings(99 * 1024 * 1024, 100 * 1024 * 1024);
    assert.equal(full.isDifferential, false);
    assert.equal(full.savedPercent, 0);
  });

  it('parses GitHub Releases arrays respecting prerelease filtering and blockmap detection', () => {
    const releases = [
      {
        tag_name: 'v2.3.0-beta.1',
        prerelease: true,
        draft: false,
        published_at: '2026-12-22T00:00:00Z',
        body: 'Beta features',
        html_url: 'https://github.com/ivaolivarihs-ops/RushDesktop/releases/tag/v2.3.0-beta.1',
        assets: [
          { name: 'RUSH-Setup-2.3.0-beta.1-x64.exe', size: 100_000_000 },
          { name: 'RUSH-Setup-2.3.0-beta.1-x64.exe.blockmap', size: 105_000 },
        ],
      },
      {
        tag_name: 'v2.2.1',
        prerelease: false,
        draft: false,
        published_at: '2026-12-21T00:00:00Z',
        body: 'SATA fixes and faster search',
        html_url: 'https://github.com/ivaolivarihs-ops/RushDesktop/releases/tag/v2.2.1',
        assets: [
          { name: 'RUSH-Setup-2.2.1-x64.exe', size: 96_000_000 },
          { name: 'RUSH-Setup-2.2.1-x64.exe.blockmap', size: 98_000 },
        ],
      },
    ];

    const stable = parseGitHubReleasePayload(releases, '2.2.0', false);
    assert.equal(stable.hasUpdate, true);
    assert.equal(stable.latestVersion, '2.2.1');
    assert.equal(stable.hasBlockmap, true);
    assert.equal(stable.fullInstallerBytes, 96_000_000);

    const beta = parseGitHubReleasePayload(releases, '2.2.0', true);
    assert.equal(beta.hasUpdate, true);
    assert.equal(beta.latestVersion, '2.3.0-beta.1');
    assert.equal(beta.hasBlockmap, true);

    const upToDate = parseGitHubReleasePayload(releases, '2.2.1', false);
    assert.equal(upToDate.hasUpdate, false);
  });
});
