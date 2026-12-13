import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import DashboardLayout from '../layouts/DashboardLayout';
import PageHeading from '../components/Dashboard/PageHeading';
import {
  Acquiring,
  Callsign,
  Coords,
  EmptyState,
  Notice,
  Panel,
  PlayerHead,
  Presence,
  ReadoutStrip,
  Row,
  Rows,
  Stat,
  TpsReadout,
} from '../components/ui';
import * as mcApi from '../lib/mcApi';
import type { McPlayer, ServerStatus } from '../types';

/**
 * Ported from the external dashboard's Pages/Dashboard/Overview.tsx. Inertia's server-injected
 * `status`/`players`/`apiReachable` props became a plain useEffect fetch on mount: no
 * PHP controller to pre-populate them here, the mod's own /api/* is called directly.
 */

export default function Overview() {
  const [status, setStatus] = useState<Partial<ServerStatus> | null>(null);
  const [players, setPlayers] = useState<McPlayer[]>([]);
  const [apiReachable, setApiReachable] = useState(true);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    Promise.all([mcApi.status(), mcApi.players()])
      .then(([s, p]) => {
        setStatus(s);
        setPlayers(p);
        setApiReachable(true);
      })
      .catch(() => setApiReachable(false))
      .finally(() => setLoading(false));
  }, []);

  if (loading) {
    return (
      <DashboardLayout>
        <PageHeading title="Server overview" subtitle="Live status pulled straight from the mod's API." />
        <Acquiring lines={3} className="max-w-[720px]" />
      </DashboardLayout>
    );
  }

  if (!apiReachable || !status) {
    return (
      <DashboardLayout>
        <PageHeading title="Server overview" subtitle="Live status pulled straight from the mod's API." />
        <Notice tone="err" code="NO LINK" className="max-w-[720px]">
          <strong className="font-semibold">Can't reach the game server.</strong> The dashboard couldn't reach the mod's own
          API. This shouldn't normally happen for the internal dashboard, since it's the same process: check the server
          console for errors.
        </Notice>
      </DashboardLayout>
    );
  }

  const uptime = status.uptimeSeconds
    ? `${Math.floor(status.uptimeSeconds / 86400)}d ${Math.floor((status.uptimeSeconds % 86400) / 3600)}h`
    : '··';

  return (
    <DashboardLayout>
      <PageHeading
        title="Server overview"
        subtitle="Live status pulled straight from the mod's API."
        readout={<TpsReadout tps={status.tps} />}
      />

      <div className="flex flex-col gap-12">
        <ReadoutStrip>
          <Stat
            label="Players"
            value={`${status.onlineCount ?? 0}/${status.maxPlayers ?? '··'}`}
            hint={status.maxPlayers != null ? `OF ${status.maxPlayers} SLOTS` : undefined}
          />
          <Stat label="TPS" value={status.tps?.toFixed(1) ?? '··'} hint="TICKS PER SECOND" />
          <Stat label="Uptime" value={uptime} />
          <Stat label="Memory" value={`${status.memoryUsedMb ?? 0}/${status.memoryMaxMb ?? 0}`} hint="MB USED" />
        </ReadoutStrip>

        <Panel
          title="Online now"
          meta={`${players.length} ONLINE`}
          flush
          action={
            <Link to="/players" className="link text-[13px]">
              View all <span aria-hidden="true">→</span>
            </Link>
          }
        >
          {players.length === 0 ? (
            <EmptyState code="NO PLAYERS" title="Nobody's online right now." />
          ) : (
            <Rows>
              {players.slice(0, 6).map((p) => (
                <Row key={p.uuid} status="online" className="flex flex-wrap items-center gap-3">
                  <PlayerHead uuid={p.uuid} name={p.username} size={20} />
                  <Callsign className="min-w-0 flex-1 truncate">{p.username}</Callsign>
                  <Presence online compact />
                  <Coords x={p.x} y={p.y} z={p.z} dimension={p.dimension} className="text-ink-2" />
                </Row>
              ))}
            </Rows>
          )}
        </Panel>
      </div>
    </DashboardLayout>
  );
}
