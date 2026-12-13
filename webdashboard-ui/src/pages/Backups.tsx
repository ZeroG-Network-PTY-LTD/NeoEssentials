import { useEffect, useState, type FormEvent, type FormEventHandler, type ReactNode } from 'react';
import DashboardLayout from '../layouts/DashboardLayout';
import PageHeading from '../components/Dashboard/PageHeading';
import {
  Acquiring,
  Button,
  Callsign,
  EmptyState,
  FieldHead,
  FormField,
  Instrument,
  Panel,
  Phase,
  ReadoutStrip,
  Row,
  Rows,
  Stat,
  SubmitButton,
} from '../components/ui';
import { useAuth } from '../lib/auth';
import { useToast } from '../lib/toast';
import * as mcApi from '../lib/mcApi';
import type { BackupSnapshot, BackupStatus, CloudConfig, CloudFile, CloudStatus } from '../types';

/** Ported from the external dashboard's Pages/Dashboard/Backups.tsx: useForm()/router.*()
 * became plain useState + mcApi calls; the download `<a href>` (which relied on Laravel's own
 * session cookie for auth) became a click handler using mcApi.downloadBackup()'s blob/object-URL
 * approach, since a bare anchor can't attach this SPA's Bearer token. */

/** One cloud provider: link state, its config form and the files already uploaded there. */
function CloudProvider({
  label,
  title,
  configured,
  detail,
  onSave,
  onTest,
  files,
  children,
}: {
  label: string;
  title: string;
  configured: boolean;
  detail?: ReactNode;
  onSave: FormEventHandler<HTMLFormElement>;
  onTest: () => void;
  files: { key: string; name: string; onDelete: () => void }[];
  children: ReactNode;
}) {
  return (
    <Instrument label={label} title={title} className="h-fit">
      <div className="flex flex-col gap-5">
        <div className="flex flex-wrap items-center gap-2">
          <Phase status={configured ? 'linked' : 'unlinked'} label={configured ? 'Configured' : 'Not configured'} />
          {configured && detail && <Callsign className="min-w-0 truncate text-[13px] text-ink-2">{detail}</Callsign>}
        </div>
        <form onSubmit={onSave} className="flex flex-col gap-3">
          {children}
          <div className="flex gap-2">
            <SubmitButton variant="secondary" size="sm">Save</SubmitButton>
            <Button variant="ghost" size="sm" onClick={onTest}>
              Test
            </Button>
          </div>
        </form>
        {files.length > 0 && (
          <div>
            <FieldHead label="Uploaded files" fieldId={`${files.length} FILE${files.length === 1 ? '' : 'S'}`} />
            <ul className="border-y border-rule">
              {files.map((f) => (
                <li key={f.key} className="flex items-center gap-2 border-b border-rule py-1 last:border-b-0">
                  <Callsign className="min-w-0 flex-1 truncate text-[12px]" title={f.name}>
                    {f.name}
                  </Callsign>
                  <Button variant="ghost" size="sm" onClick={f.onDelete} className="text-danger">
                    Delete
                  </Button>
                </li>
              ))}
            </ul>
          </div>
        )}
      </div>
    </Instrument>
  );
}

export default function Backups() {
  const { isAdmin, can } = useAuth();
  const { showToast } = useToast();
  const [status, setStatus] = useState<BackupStatus | null>(null);
  const [snapshots, setSnapshots] = useState<BackupSnapshot[]>([]);
  const [cloudStatusState, setCloudStatusState] = useState<CloudStatus | null>(null);
  const [cloudConfigState, setCloudConfigState] = useState<CloudConfig | null>(null);
  const [dropboxFiles, setDropboxFiles] = useState<CloudFile[]>([]);
  const [googleFiles, setGoogleFiles] = useState<CloudFile[]>([]);
  const [oneDriveFiles, setOneDriveFiles] = useState<CloudFile[]>([]);
  const [loading, setLoading] = useState(true);
  const [targets, setTargets] = useState<string[]>([]);
  const [backupName, setBackupName] = useState('');

  const [dropboxToken, setDropboxToken] = useState('');
  const [dropboxPath, setDropboxPath] = useState('/NeoEssentials-Backups');
  const [googleClientId, setGoogleClientId] = useState('');
  const [googleClientSecret, setGoogleClientSecret] = useState('');
  const [googleRefreshToken, setGoogleRefreshToken] = useState('');
  const [googleFolderId, setGoogleFolderId] = useState('');
  const [oneDriveClientId, setOneDriveClientId] = useState('');
  const [oneDriveClientSecret, setOneDriveClientSecret] = useState('');
  const [oneDriveRefreshToken, setOneDriveRefreshToken] = useState('');
  const [oneDrivePath, setOneDrivePath] = useState('/NeoEssentials-Backups');

  const refresh = () => {
    const promises: [Promise<BackupStatus>, Promise<BackupSnapshot[]>, Promise<CloudStatus | null>, Promise<CloudConfig | null>] = [
      mcApi.backupStatus(),
      mcApi.backupList(),
      isAdmin || can('cloud', true) ? mcApi.cloudStatus() : Promise.resolve(null),
      isAdmin || can('cloud', true) ? mcApi.cloudConfig() : Promise.resolve(null),
    ];
    Promise.all(promises)
      .then(([s, snaps, cs, cc]) => {
        setStatus(s);
        setSnapshots(snaps);
        setCloudStatusState(cs);
        setCloudConfigState(cc);
        setTargets((s.availableTargets ?? []).map((t) => t.key));

        // Only list files for a provider once it's actually configured: calling
        // /api/cloud/files/{provider} before that always 400s (nothing to list), which
        // threw an unhandled rejection into the console on every Backups page load
        // regardless of whether the admin had configured anything at all.
        if ((isAdmin || can('cloud', true)) && cc?.dropbox.configured) mcApi.cloudDropboxFiles().then(setDropboxFiles).catch(() => setDropboxFiles([]));
        if ((isAdmin || can('cloud', true)) && cc?.googleDrive.configured) mcApi.cloudGoogleFiles().then(setGoogleFiles).catch(() => setGoogleFiles([]));
        if ((isAdmin || can('cloud', true)) && cc?.oneDrive.configured) mcApi.cloudOneDriveFiles().then(setOneDriveFiles).catch(() => setOneDriveFiles([]));
      })
      .finally(() => setLoading(false));
  };

  useEffect(refresh, []);

  const toggleTarget = (key: string) => setTargets((t) => (t.includes(key) ? t.filter((k) => k !== key) : [...t, key]));

  const createBackup = async (e: FormEvent) => {
    e.preventDefault();
    try {
      await mcApi.createBackup(backupName, targets);
      showToast('Backup created.');
      setBackupName('');
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Create failed.', true);
    }
  };

  const download = async (name: string) => {
    try {
      await mcApi.downloadBackup(name);
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Download failed.', true);
    }
  };

  const restore = async (name: string) => {
    if (!confirm(`Restore snapshot '${name}'? A pre-restore backup will be made automatically.`)) return;
    try {
      await mcApi.restoreBackup(name);
      showToast(`Restored '${name}'.`);
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Restore failed.', true);
    }
  };

  const destroy = async (name: string) => {
    if (!confirm(`Delete snapshot '${name}'?`)) return;
    try {
      await mcApi.deleteBackup(name);
      showToast(`Deleted '${name}'.`);
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Delete failed.', true);
    }
  };

  const saveDropbox = async (e: FormEvent) => {
    e.preventDefault();
    try {
      await mcApi.configureDropbox(dropboxToken, dropboxPath);
      showToast('Saved Dropbox config.');
      setDropboxToken('');
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Save failed.', true);
    }
  };

  const saveGoogle = async (e: FormEvent) => {
    e.preventDefault();
    try {
      await mcApi.configureGoogleDrive(googleRefreshToken, googleClientId, googleClientSecret, googleFolderId);
      showToast('Saved Google Drive config.');
      setGoogleRefreshToken('');
      setGoogleClientSecret('');
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Save failed.', true);
    }
  };

  const testDropbox = async () => {
    try {
      await mcApi.testDropbox();
      showToast('Dropbox connection OK.');
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Test failed.', true);
    }
  };

  const testGoogle = async () => {
    try {
      await mcApi.testGoogleDrive();
      showToast('Google Drive connection OK.');
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Test failed.', true);
    }
  };

  const saveOneDrive = async (e: FormEvent) => {
    e.preventDefault();
    try {
      await mcApi.configureOneDrive(oneDriveRefreshToken, oneDriveClientId, oneDriveClientSecret, oneDrivePath);
      showToast('Saved OneDrive config.');
      setOneDriveRefreshToken('');
      setOneDriveClientSecret('');
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Save failed.', true);
    }
  };

  const testOneDrive = async () => {
    try {
      await mcApi.testOneDrive();
      showToast('OneDrive connection OK.');
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Test failed.', true);
    }
  };

  const uploadDropbox = async (name: string) => {
    try {
      await mcApi.uploadBackupToDropbox(name);
      showToast(`Uploaded '${name}' to Dropbox.`);
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Upload failed.', true);
    }
  };

  const uploadGoogle = async (name: string) => {
    try {
      await mcApi.uploadBackupToGoogleDrive(name);
      showToast(`Uploaded '${name}' to Google Drive.`);
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Upload failed.', true);
    }
  };

  const uploadOneDrive = async (name: string) => {
    try {
      await mcApi.uploadBackupToOneDrive(name);
      showToast(`Uploaded '${name}' to OneDrive.`);
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Upload failed.', true);
    }
  };

  const deleteDropboxFile = async (path: string) => {
    if (!confirm(`Delete '${path}' from Dropbox?`)) return;
    try {
      await mcApi.deleteDropboxFile(path);
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Delete failed.', true);
    }
  };

  const deleteGoogleFile = async (id: string) => {
    if (!confirm('Delete this file from Google Drive?')) return;
    try {
      await mcApi.deleteGoogleDriveFile(id);
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Delete failed.', true);
    }
  };

  const deleteOneDriveFile = async (id: string) => {
    if (!confirm('Delete this file from OneDrive?')) return;
    try {
      await mcApi.deleteOneDriveFile(id);
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Delete failed.', true);
    }
  };

  if (loading || !status) {
    return (
      <DashboardLayout>
        <PageHeading title="Backups" />
        <Acquiring lines={3} className="max-w-[720px]" />
      </DashboardLayout>
    );
  }

  const canBackups = isAdmin || can('backups', true);
  const canCloud = isAdmin || can('cloud', true);
  const inputClass = 'field font-mono';

  return (
    <DashboardLayout>
      <PageHeading title="Backups" count={snapshots.length} countLabel="SNAPSHOTS" />

      <div className="flex flex-col gap-12">
        <ReadoutStrip>
          <Stat label="Snapshots" value={`${status.count}/${status.maxSnapshots}`} />
          <Stat label="Total size" value={`${status.totalSizeMb} MB`} />
          <Stat
            label="Last backup"
            value={<span className="text-[1rem]">{status.lastBackup ? new Date(status.lastBackup).toLocaleString() : 'never'}</span>}
          />
        </ReadoutStrip>

        <div className={canBackups ? 'grid gap-12 lg:grid-cols-[minmax(0,1fr)_340px]' : ''}>
          <Panel title="Snapshots" meta={`${snapshots.length} SNAPSHOT${snapshots.length === 1 ? '' : 'S'}`} flush>
            {snapshots.length === 0 ? (
              <EmptyState code="NO SNAPSHOTS" title="No snapshots yet." />
            ) : (
              <Rows>
                {snapshots.map((s) => (
                  <Row key={s.filename} className="grid-cols-1 gap-2">
                    <div className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1">
                      <Callsign className="min-w-0 truncate">{s.name}</Callsign>
                      <span className="readout text-ink-2">
                        {s.sizeMb ?? (s.sizeBytes / 1_048_576).toFixed(2)} MB · {s.created === 'unknown' ? 'unknown' : new Date(s.created).toLocaleString()}
                      </span>
                    </div>
                    <div className="flex flex-wrap gap-2">
                      <Button size="sm" onClick={() => download(s.name)}>
                        Download
                      </Button>
                      {canCloud && (
                        <>
                          {cloudStatusState?.providers.dropbox.configured && (
                            <Button size="sm" onClick={() => uploadDropbox(s.name)}>
                              Dropbox <span className="btn-glyph" aria-hidden="true">↗</span>
                            </Button>
                          )}
                          {cloudStatusState?.providers.googleDrive.configured && (
                            <Button size="sm" onClick={() => uploadGoogle(s.name)}>
                              Drive <span className="btn-glyph" aria-hidden="true">↗</span>
                            </Button>
                          )}
                          {cloudStatusState?.providers.oneDrive.configured && (
                            <Button size="sm" onClick={() => uploadOneDrive(s.name)}>
                              OneDrive <span className="btn-glyph" aria-hidden="true">↗</span>
                            </Button>
                          )}
                        </>
                      )}
                      {canBackups && (
                        <>
                          <Button variant="ok" size="sm" onClick={() => restore(s.name)}>
                            Restore
                          </Button>
                          <Button variant="danger" size="sm" onClick={() => destroy(s.name)}>
                            Delete
                          </Button>
                        </>
                      )}
                    </div>
                  </Row>
                ))}
              </Rows>
            )}
          </Panel>

          {canBackups && (
            <Instrument label="NEW BACKUP" title="Create backup" className="h-fit">
              <form onSubmit={createBackup} className="flex flex-col gap-5">
                <FormField label="Name (optional)" htmlFor="backup-name">
                  <input id="backup-name" value={backupName} onChange={(e) => setBackupName(e.target.value)} className={inputClass} />
                </FormField>
                <div role="group" aria-labelledby="backup-targets-label">
                  <FieldHead labelId="backup-targets-label" label="Targets" fieldId={`${targets.length} SEL`} />
                  <div className="option-well">
                    {(status.availableTargets ?? []).map((t) => (
                      <label key={t.key}>
                        <input type="checkbox" checked={targets.includes(t.key)} onChange={() => toggleTarget(t.key)} />
                        <span className="mono text-[13px]">{t.key}</span>
                        {!t.exists && <span className="code-micro text-ink-2">(missing)</span>}
                      </label>
                    ))}
                  </div>
                </div>
                <div>
                  <SubmitButton disabled={targets.length === 0}>Create</SubmitButton>
                </div>
              </form>
            </Instrument>
          )}
        </div>

        {canCloud && cloudConfigState && (
          <section aria-labelledby="cloud-heading">
            <div className="panel-head">
              <h2 id="cloud-heading" className="section-title">
                Cloud storage
              </h2>
            </div>
            <div className="panel-body grid gap-12 md:grid-cols-2 xl:grid-cols-3">
              <CloudProvider
                label="DROPBOX"
                title="Dropbox"
                configured={cloudConfigState.dropbox.configured}
                detail={cloudConfigState.dropbox.tokenMasked}
                onSave={saveDropbox}
                onTest={testDropbox}
                files={dropboxFiles.map((f) => ({
                  key: (f.path as string) ?? f.name,
                  name: f.name,
                  onDelete: () => deleteDropboxFile((f.path as string) ?? f.name),
                }))}
              >
                <input
                  type="password"
                  placeholder="Access token"
                  aria-label="Dropbox access token"
                  value={dropboxToken}
                  onChange={(e) => setDropboxToken(e.target.value)}
                  className={inputClass}
                />
                <input
                  placeholder="Upload path"
                  aria-label="Dropbox upload path"
                  value={dropboxPath}
                  onChange={(e) => setDropboxPath(e.target.value)}
                  className={inputClass}
                />
              </CloudProvider>

              <CloudProvider
                label="GOOGLE DRIVE"
                title="Google Drive"
                configured={cloudConfigState.googleDrive.configured}
                detail={`folder ${cloudConfigState.googleDrive.folderId}`}
                onSave={saveGoogle}
                onTest={testGoogle}
                files={googleFiles.map((f) => ({
                  key: (f.id as string) ?? f.name,
                  name: f.name,
                  onDelete: () => deleteGoogleFile((f.id as string) ?? ''),
                }))}
              >
                <input
                  placeholder="Client ID"
                  aria-label="Google Drive client ID"
                  value={googleClientId}
                  onChange={(e) => setGoogleClientId(e.target.value)}
                  className={inputClass}
                />
                <input
                  type="password"
                  placeholder="Client secret"
                  aria-label="Google Drive client secret"
                  value={googleClientSecret}
                  onChange={(e) => setGoogleClientSecret(e.target.value)}
                  className={inputClass}
                />
                <input
                  type="password"
                  placeholder="Refresh token"
                  aria-label="Google Drive refresh token"
                  value={googleRefreshToken}
                  onChange={(e) => setGoogleRefreshToken(e.target.value)}
                  className={inputClass}
                />
                <input
                  placeholder="Folder ID"
                  aria-label="Google Drive folder ID"
                  value={googleFolderId}
                  onChange={(e) => setGoogleFolderId(e.target.value)}
                  className={inputClass}
                />
              </CloudProvider>

              <CloudProvider
                label="ONEDRIVE"
                title="OneDrive"
                configured={cloudConfigState.oneDrive.configured}
                detail={cloudConfigState.oneDrive.uploadPath}
                onSave={saveOneDrive}
                onTest={testOneDrive}
                files={oneDriveFiles.map((f) => ({
                  key: (f.id as string) ?? f.name,
                  name: f.name,
                  onDelete: () => deleteOneDriveFile((f.id as string) ?? ''),
                }))}
              >
                <input
                  placeholder="Client ID"
                  aria-label="OneDrive client ID"
                  value={oneDriveClientId}
                  onChange={(e) => setOneDriveClientId(e.target.value)}
                  className={inputClass}
                />
                <input
                  type="password"
                  placeholder="Client secret"
                  aria-label="OneDrive client secret"
                  value={oneDriveClientSecret}
                  onChange={(e) => setOneDriveClientSecret(e.target.value)}
                  className={inputClass}
                />
                <input
                  type="password"
                  placeholder="Refresh token"
                  aria-label="OneDrive refresh token"
                  value={oneDriveRefreshToken}
                  onChange={(e) => setOneDriveRefreshToken(e.target.value)}
                  className={inputClass}
                />
                <input
                  placeholder="Upload path"
                  aria-label="OneDrive upload path"
                  value={oneDrivePath}
                  onChange={(e) => setOneDrivePath(e.target.value)}
                  className={inputClass}
                />
              </CloudProvider>
            </div>
          </section>
        )}
      </div>
    </DashboardLayout>
  );
}
