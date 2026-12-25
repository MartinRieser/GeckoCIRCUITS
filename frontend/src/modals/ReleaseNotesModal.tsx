/**
 * VS Code-style Release Notes & Auto-Update modal.
 *
 * Displays:
 * - "What's New" changelog entries bundled offline from `docs/resources/changelog.md`
 *   (opens automatically once after upgrading to a new version, or anytime by clicking
 *   the navbar version badge).
 * - "Updates" tab showing available signed update details, download/install progress,
 *   skip-version, manual check, and auto-check preferences.
 */
import { useEffect, useMemo, useState } from 'react';
import {
  findReleaseEntry,
  formatVersionBadge,
  getBundledChangelogMarkdown,
  parseChangelogMarkdown,
} from '../tools/releaseNotes';
import type { AutoUpdaterState } from '../tools/useAutoUpdater';

const GITHUB_RELEASES_URL = 'https://github.com/MartinRieser/GeckoCIRCUITS/releases';

export interface ReleaseNotesModalProps {
  isOpen: boolean;
  /** Currently running app version (e.g. "52-2026"). */
  currentVersion: string | null;
  /** Initial tab when opened (`whats-new` or `updates`). */
  initialTab?: 'whats-new' | 'updates';
  updater: AutoUpdaterState;
  onClose: () => void;
}

/**
 * Renders inline backticks as `<code>` spans without dangerouslySetInnerHTML.
 */
function renderInlineCode(text: string) {
  const parts = text.split(/(`[^`]+`)/g);
  return parts.map((part, idx) => {
    if (part.startsWith('`') && part.endsWith('`') && part.length >= 2) {
      return <code key={idx}>{part.slice(1, -1)}</code>;
    }
    return <span key={idx}>{part}</span>;
  });
}

export function ReleaseNotesModal({
  isOpen,
  currentVersion,
  initialTab = 'whats-new',
  updater,
  onClose,
}: ReleaseNotesModalProps) {
  const [tab, setTab] = useState<'whats-new' | 'updates'>(initialTab);

  useEffect(() => {
    if (isOpen) {
      setTab(initialTab);
    }
  }, [isOpen, initialTab]);

  useEffect(() => {
    if (!isOpen) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.preventDefault();
        onClose();
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [isOpen, onClose]);

  const entries = useMemo(() => parseChangelogMarkdown(getBundledChangelogMarkdown()), []);
  const activeEntry = useMemo(
    () => findReleaseEntry(entries, currentVersion),
    [entries, currentVersion],
  );

  if (!isOpen) return null;

  const badge = formatVersionBadge(currentVersion ?? activeEntry?.version);
  const avail = updater.availableUpdate;

  return (
    <div className="modal-backdrop" onClick={onClose} role="presentation">
      <div
        className="modal-card release-notes-modal"
        data-testid="release-notes-modal"
        onClick={(e) => e.stopPropagation()}
        role="dialog"
        aria-modal="true"
        aria-labelledby="release-notes-title"
      >
        <div className="modal-header">
          <div className="modal-title-group">
            <h2 id="release-notes-title" className="modal-title">
              {tab === 'updates' && avail
                ? `Update Available: ${formatVersionBadge(avail.version)}`
                : `Release Notes${badge ? ` — ${badge}` : ''}`}
            </h2>
          </div>
          <button type="button" className="modal-close-btn" onClick={onClose} aria-label="Close">
            ✕
          </button>
        </div>

        <div className="calc-tabs" role="tablist">
          <button
            type="button"
            role="tab"
            aria-selected={tab === 'whats-new'}
            data-testid="release-tab-whats-new"
            className={`calc-tab${tab === 'whats-new' ? ' active' : ''}`}
            onClick={() => setTab('whats-new')}
          >
            What&apos;s New
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={tab === 'updates'}
            data-testid="release-tab-updates"
            className={`calc-tab${tab === 'updates' ? ' active' : ''}`}
            onClick={() => setTab('updates')}
          >
            Updates{avail ? ' •' : ''}
          </button>
        </div>

        <div className="modal-body release-notes-body">
          {tab === 'whats-new' ? (
            activeEntry ? (
              <div className="release-notes-content">
                <div className="release-notes-heading">
                  <strong>{activeEntry.heading}</strong>
                  {activeEntry.subtitle && (
                    <span className="release-notes-subtitle">{activeEntry.subtitle}</span>
                  )}
                </div>
                {activeEntry.sections.map((section) => (
                  <section key={section.heading} className="release-notes-section">
                    <h3>{section.heading}</h3>
                    <ul>
                      {section.items.map((item, idx) => (
                        <li key={idx}>
                          {item.title && <strong>{item.title}: </strong>}
                          {renderInlineCode(item.body)}
                        </li>
                      ))}
                    </ul>
                  </section>
                ))}
              </div>
            ) : (
              <p className="modal-field-hint">
                No bundled release notes found. View all releases on GitHub.
              </p>
            )
          ) : (
            <div className="release-updates-panel">
              <p className="release-update-row">
                <span>Current version:</span>
                <strong>{badge || 'Unknown'}</strong>
              </p>

              {avail ? (
                <div className="release-update-box" data-testid="update-available-box">
                  <p className="release-update-row">
                    <span>Latest version:</span>
                    <strong>{formatVersionBadge(avail.version)}</strong>
                  </p>
                  {avail.notes ? (
                    <pre className="release-update-notes">{avail.notes}</pre>
                  ) : (
                    <p className="modal-field-hint">
                      See GitHub Releases for the full changelog.
                    </p>
                  )}
                  <div className="release-update-actions">
                    <button
                      type="button"
                      className="modal-btn primary"
                      data-testid="install-update-btn"
                      disabled={updater.status === 'downloading'}
                      onClick={() => void updater.installUpdate()}
                    >
                      {updater.status === 'downloading'
                        ? 'Downloading & Installing…'
                        : 'Install & Restart'}
                    </button>
                    <button
                      type="button"
                      className="modal-btn secondary"
                      data-testid="skip-update-btn"
                      disabled={updater.status === 'downloading'}
                      onClick={updater.skipAvailableUpdate}
                    >
                      Skip Version
                    </button>
                  </div>
                </div>
              ) : (
                <div className="release-update-status" data-testid="update-status-message">
                  {updater.status === 'checking' && 'Checking for updates…'}
                  {updater.status === 'up-to-date' &&
                    (updater.errorMessage || `You are running the latest version (${badge}).`)}
                  {updater.status === 'error' && (
                    <span className="release-update-error">
                      {updater.errorMessage || 'Update check failed.'}
                    </span>
                  )}
                  {updater.status === 'idle' &&
                    (updater.isDesktopApp
                      ? 'No update pending. Click Check for Updates to query GitHub Releases.'
                      : 'In-app auto-updates are available in the GeckoCIRCUITS desktop app.')}
                </div>
              )}

              <div className="release-update-prefs">
                <label className="release-pref-label">
                  <input
                    type="checkbox"
                    checked={updater.autoCheckEnabled}
                    onChange={(e) => updater.setAutoCheckEnabled(e.target.checked)}
                  />
                  Automatically check for updates on startup
                </label>
                <label className="release-pref-label">
                  <input
                    type="checkbox"
                    checked={updater.showWhatsNewEnabled}
                    onChange={(e) => updater.setShowWhatsNewEnabled(e.target.checked)}
                  />
                  Show &quot;What&apos;s New&quot; release notes after updating
                </label>
              </div>
            </div>
          )}
        </div>

        <div className="modal-footer">
          <a
            href={GITHUB_RELEASES_URL}
            target="_blank"
            rel="noreferrer"
            className="modal-btn secondary release-notes-link"
          >
            Full Changelog on GitHub
          </a>
          <button
            type="button"
            className="modal-btn secondary"
            data-testid="check-updates-btn"
            disabled={updater.status === 'checking' || updater.status === 'downloading'}
            onClick={() => {
              setTab('updates');
              void updater.checkForUpdates({ manual: true });
            }}
          >
            {updater.status === 'checking' ? 'Checking…' : 'Check for Updates'}
          </button>
          <button type="button" className="modal-btn primary" onClick={onClose}>
            Close
          </button>
        </div>
      </div>
    </div>
  );
}
