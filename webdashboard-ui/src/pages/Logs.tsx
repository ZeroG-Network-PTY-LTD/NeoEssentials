import { useEffect, useState } from 'react';
import DashboardLayout from '../layouts/DashboardLayout';
import PageHeading from '../components/Dashboard/PageHeading';
import { Acquiring, Callsign, EmptyState, Panel, Phase, Row, Rows } from '../components/ui';
import * as mcApi from '../lib/mcApi';
import type { LogEntry } from '../types';

/** Ported verbatim from the external dashboard's Pages/Dashboard/Logs.tsx: read-only, no
 * mutations, so nothing Inertia-specific to replace beyond the initial data fetch. Entry types
 * (join/leave/command/chat) map onto the JON/LVE/CMD/CHT phase codes. */

function formatTime(ts: number): string {
  return new Date(ts * 1000).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
}

export default function Logs() {
  const [entries, setEntries] = useState<LogEntry[]>([]);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    mcApi.logs().then(setEntries).finally(() => setLoading(false));
  }, []);

  if (loading) {
    return (
      <DashboardLayout>
        <PageHeading title="Activity log" subtitle="Recent joins, leaves, commands, and chat." />
        <Acquiring lines={4} className="max-w-[720px]" />
      </DashboardLayout>
    );
  }

  return (
    <DashboardLayout>
      <PageHeading
        title="Activity log"
        count={entries.length}
        countLabel="ENTRIES"
        subtitle="Recent joins, leaves, commands, and chat."
      />

      <Panel title="Recent activity" meta={`${entries.length} ENTRIES`} flush>
        {entries.length === 0 ? (
          <EmptyState code="NO ACTIVITY" title="No activity yet." />
        ) : (
          <Rows>
            {entries.map((entry, i) => (
              <Row key={i} status={entry.type} className="grid-cols-[3.5rem_4rem_minmax(0,1fr)] items-center gap-3">
                <span className="readout text-ink-2">{formatTime(entry.timestamp)}</span>
                <Phase status={entry.type} compact />
                <span className="min-w-0 break-words text-[13px] text-ink-2">
                  <Callsign>{entry.username}</Callsign>: <span className="mono">{entry.message}</span>
                </span>
              </Row>
            ))}
          </Rows>
        )}
      </Panel>
    </DashboardLayout>
  );
}
