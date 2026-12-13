import { useEffect, useState, type FormEvent } from 'react';
import DashboardLayout from '../layouts/DashboardLayout';
import PageHeading from '../components/Dashboard/PageHeading';
import {
  Acquiring,
  Button,
  Callsign,
  EmptyState,
  FormField,
  Instrument,
  Panel,
  Phase,
  Row,
  Rows,
  SubmitButton,
  SwitchBank,
} from '../components/ui';
import { useToast } from '../lib/toast';
import * as mcApi from '../lib/mcApi';
import type { IPBanEntry, MuteEntry } from '../types';

function formatDate(ms: number) {
  return ms ? new Date(ms).toLocaleString() : '··';
}

// Mirrors the mod's own isValidIpAddress() check (ModerationEndpoint): catches an obvious
// typo (pasted a username, stray space) before making a round trip, rather than letting the
// backend reject it. The backend validates independently either way.
const IPV4_RE = /^(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)(\.(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)){3}$/;
const IPV6_RE = /^([0-9a-fA-F]{0,4}:){2,7}[0-9a-fA-F]{0,4}$/;
function isValidIp(value: string): boolean {
  return IPV4_RE.test(value) || IPV6_RE.test(value);
}

export default function IpBans() {
  const { showToast } = useToast();

  const [bans, setBans] = useState<IPBanEntry[]>([]);
  const [bansLoading, setBansLoading] = useState(true);
  const [showAllBans, setShowAllBans] = useState(false);
  const [banBusy, setBanBusy] = useState<string | null>(null);

  const [mutes, setMutes] = useState<MuteEntry[]>([]);
  const [mutesLoading, setMutesLoading] = useState(true);
  const [muteBusy, setMuteBusy] = useState<string | null>(null);

  const [banIp, setBanIp] = useState('');
  const [banReason, setBanReason] = useState('');
  const [banDuration, setBanDuration] = useState('');
  const [banSubmitting, setBanSubmitting] = useState(false);

  const [muteIp, setMuteIp] = useState('');
  const [muteReason, setMuteReason] = useState('');
  const [muteDuration, setMuteDuration] = useState('');
  const [muteSubmitting, setMuteSubmitting] = useState(false);

  const refreshBans = (all = showAllBans) => {
    setBansLoading(true);
    mcApi.ipBans(all).then(setBans).finally(() => setBansLoading(false));
  };

  const refreshMutes = () => {
    setMutesLoading(true);
    mcApi.ipMutes().then(setMutes).finally(() => setMutesLoading(false));
  };

  useEffect(() => refreshBans(showAllBans), [showAllBans]);
  useEffect(refreshMutes, []);

  const submitBan = async (e: FormEvent) => {
    e.preventDefault();
    if (!banIp.trim() || !banReason.trim()) return;
    if (!isValidIp(banIp.trim())) {
      showToast('Enter a valid IPv4 or IPv6 address.', true);
      return;
    }
    setBanSubmitting(true);
    try {
      await mcApi.createIpBan(banIp.trim(), banReason.trim(), banDuration.trim() || undefined);
      showToast(`IP ${banIp.trim()} banned.`);
      setBanIp('');
      setBanReason('');
      setBanDuration('');
      refreshBans();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Failed to ban IP.', true);
    } finally {
      setBanSubmitting(false);
    }
  };

  const unbanIp = async (ip: string) => {
    setBanBusy(ip);
    try {
      await mcApi.removeIpBan(ip);
      showToast(`IP ${ip} unbanned.`);
      refreshBans();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Unban failed.', true);
    } finally {
      setBanBusy(null);
    }
  };

  const submitMute = async (e: FormEvent) => {
    e.preventDefault();
    if (!muteIp.trim()) return;
    if (!isValidIp(muteIp.trim())) {
      showToast('Enter a valid IPv4 or IPv6 address.', true);
      return;
    }
    setMuteSubmitting(true);
    try {
      await mcApi.createIpMute(muteIp.trim(), muteReason.trim(), muteDuration.trim() || undefined);
      showToast(`IP ${muteIp.trim()} muted.`);
      setMuteIp('');
      setMuteReason('');
      setMuteDuration('');
      refreshMutes();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Failed to mute IP.', true);
    } finally {
      setMuteSubmitting(false);
    }
  };

  const unmuteIp = async (ip: string) => {
    setMuteBusy(ip);
    try {
      await mcApi.removeIpMute(ip);
      showToast(`IP ${ip} unmuted.`);
      refreshMutes();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Unmute failed.', true);
    } finally {
      setMuteBusy(null);
    }
  };

  const rowClass = 'grid-cols-[auto_minmax(0,1fr)] items-start gap-3 sm:grid-cols-[auto_minmax(0,1fr)_auto]';
  const rowActionClass = 'col-start-2 justify-self-start sm:col-start-auto sm:justify-self-end';

  return (
    <DashboardLayout>
      <PageHeading
        title="IP bans"
        count={bans.length}
        countLabel={showAllBans ? 'BANS' : 'ACTIVE'}
        subtitle="Bans and mutes applied at the IP-address level, separate from per-player punishments."
      />

      <div className="flex flex-col gap-12">
        <div className="grid gap-12 lg:grid-cols-[minmax(0,1fr)_340px]">
          <Panel
            title="IP bans"
            meta={`${bans.length} IP BAN${bans.length === 1 ? '' : 'S'}`}
            action={
              <SwitchBank<'active' | 'all'>
                small
                label="IP ban filter"
                value={showAllBans ? 'all' : 'active'}
                onChange={(v) => setShowAllBans(v === 'all')}
                options={[
                  { value: 'active', label: 'Active' },
                  { value: 'all', label: 'All' },
                ]}
              />
            }
            flush
          >
            {bansLoading && bans.length === 0 && <Acquiring lines={3} className="pt-4" />}
            {!bansLoading && bans.length === 0 && (
              <EmptyState code="NO BANS" title={showAllBans ? 'No IP bans on file.' : 'No active IP bans.'} />
            )}
            {bans.length > 0 && (
              <Rows>
                {bans.map((b) => (
                  <Row key={b.id} status={b.active ? 'banned' : 'expired'} className={rowClass}>
                    <Phase status={b.active ? 'banned' : 'expired'} label={b.active ? 'Active' : 'Lifted'} />
                    <div className="min-w-0">
                      <Callsign>{b.ipAddress}</Callsign>
                      <p className="mt-1 break-words text-[14px] text-ink-2">{b.reason}</p>
                      <p className="readout mt-1 text-ink-2">
                        Banned by {b.bannedBy} · {formatDate(b.banTime)}
                        {b.permanent ? ' · Permanent' : ` · Until ${formatDate(b.expireTime)}`}
                        {!b.active && b.unbannedBy && <> · Unbanned by {b.unbannedBy} · {formatDate(b.unbannedAt ?? 0)}</>}
                      </p>
                    </div>
                    {b.active && (
                      <Button
                        variant="ok"
                        size="sm"
                        onClick={() => unbanIp(b.ipAddress)}
                        disabled={banBusy === b.ipAddress}
                        className={rowActionClass}
                      >
                        Unban
                      </Button>
                    )}
                  </Row>
                ))}
              </Rows>
            )}
          </Panel>

          <Instrument label="BAN IP" title="Ban an IP" className="h-fit">
            <form onSubmit={submitBan} className="flex flex-col gap-5">
              <FormField label="IP address" htmlFor="ipban-ip">
                <input
                  id="ipban-ip"
                  value={banIp}
                  onChange={(e) => setBanIp(e.target.value)}
                  placeholder="203.0.113.42"
                  className="field font-mono"
                />
              </FormField>
              <FormField label="Reason" htmlFor="ipban-reason">
                <textarea
                  id="ipban-reason"
                  value={banReason}
                  onChange={(e) => setBanReason(e.target.value)}
                  rows={2}
                  placeholder="Why is this IP being banned?"
                  className="field resize-none"
                />
              </FormField>
              <FormField label="Duration (seconds, blank = permanent)" htmlFor="ipban-duration">
                <input
                  id="ipban-duration"
                  value={banDuration}
                  onChange={(e) => setBanDuration(e.target.value)}
                  placeholder="e.g. 86400 for 1 day"
                  className="field font-mono"
                />
              </FormField>
              <div>
                <SubmitButton variant="danger" pending={banSubmitting} pendingLabel="Banning">
                  Ban IP
                </SubmitButton>
              </div>
            </form>
          </Instrument>
        </div>

        <div className="grid gap-12 lg:grid-cols-[minmax(0,1fr)_340px]">
          <Panel title="IP mutes" meta={`${mutes.length} IP MUTE${mutes.length === 1 ? '' : 'S'}`} flush>
            {mutesLoading && mutes.length === 0 && <Acquiring lines={3} className="pt-4" />}
            {!mutesLoading && mutes.length === 0 && <EmptyState code="NO MUTES" title="No active IP mutes." />}
            {mutes.length > 0 && (
              <Rows>
                {mutes.map((m) => (
                  <Row key={m.id} status={m.active ? 'muted' : 'expired'} className={rowClass}>
                    <Phase status={m.active ? 'muted' : 'expired'} label={m.active ? 'Active' : 'Lifted'} />
                    <div className="min-w-0">
                      <Callsign>{m.target}</Callsign>
                      <p className="mt-1 break-words text-[14px] text-ink-2">{m.reason ?? 'No reason given'}</p>
                      <p className="readout mt-1 text-ink-2">
                        Muted by {m.mutedBy} · {formatDate(m.muteTime)}
                        {m.permanent ? ' · Permanent' : ` · Until ${formatDate(m.expireTime)}`}
                      </p>
                    </div>
                    {m.active && (
                      <Button
                        variant="ok"
                        size="sm"
                        onClick={() => unmuteIp(m.target)}
                        disabled={muteBusy === m.target}
                        className={rowActionClass}
                      >
                        Unmute
                      </Button>
                    )}
                  </Row>
                ))}
              </Rows>
            )}
          </Panel>

          <Instrument label="MUTE IP" title="Mute an IP" className="h-fit">
            <form onSubmit={submitMute} className="flex flex-col gap-5">
              <FormField label="IP address" htmlFor="ipmute-ip">
                <input
                  id="ipmute-ip"
                  value={muteIp}
                  onChange={(e) => setMuteIp(e.target.value)}
                  placeholder="203.0.113.42"
                  className="field font-mono"
                />
              </FormField>
              <FormField label="Reason" htmlFor="ipmute-reason">
                <textarea
                  id="ipmute-reason"
                  value={muteReason}
                  onChange={(e) => setMuteReason(e.target.value)}
                  rows={2}
                  placeholder="Why is this IP being muted?"
                  className="field resize-none"
                />
              </FormField>
              <FormField label="Duration (seconds, blank = permanent)" htmlFor="ipmute-duration">
                <input
                  id="ipmute-duration"
                  value={muteDuration}
                  onChange={(e) => setMuteDuration(e.target.value)}
                  placeholder="e.g. 3600 for 1 hour"
                  className="field font-mono"
                />
              </FormField>
              <div>
                <SubmitButton variant="secondary" pending={muteSubmitting} pendingLabel="Muting">
                  Mute IP
                </SubmitButton>
              </div>
            </form>
          </Instrument>
        </div>
      </div>
    </DashboardLayout>
  );
}
