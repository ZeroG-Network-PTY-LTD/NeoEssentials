import { useEffect, useState } from 'react';
import DashboardLayout from '../layouts/DashboardLayout';
import PageHeading from '../components/Dashboard/PageHeading';
import { Acquiring, Callsign, EmptyState, Panel, Phase, ReadoutStrip, Row, Rows, Stat } from '../components/ui';
import * as mcApi from '../lib/mcApi';
import type { Kit, KitStats } from '../types';

/** Ported verbatim from the external dashboard's Pages/Dashboard/Kits.tsx: no mutations here
 * (read-only in both apps: the mod has no create/update/delete routes for kits at all), so
 * nothing Inertia-specific to replace beyond the initial data fetch. */

const KIT_STAT_LABELS = ['Total', 'Enabled', 'With permission', 'With cooldown', 'With use limit'] as const;

export default function Kits() {
  const [kits, setKits] = useState<Kit[]>([]);
  const [stats, setStats] = useState<KitStats | null>(null);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    Promise.all([mcApi.kits(), mcApi.kitStats()])
      .then(([k, s]) => {
        setKits(k);
        setStats(s);
      })
      .finally(() => setLoading(false));
  }, []);

  if (loading || !stats) {
    return (
      <DashboardLayout>
        <PageHeading title="Kits" />
        <Acquiring lines={3} className="max-w-[720px]" />
      </DashboardLayout>
    );
  }

  const values: Record<string, number> = {
    Total: stats.total,
    Enabled: stats.enabled,
    'With permission': stats.withPermission,
    'With cooldown': stats.withCooldown,
    'With use limit': stats.withUsageLimit,
  };

  return (
    <DashboardLayout>
      <PageHeading
        title="Kits"
        count={kits.length}
        subtitle="Read-only: the mod doesn't expose a dashboard API to create/edit kits yet. Configure kits in-game or via kits.json."
      />

      <div className="flex flex-col gap-12">
        <ReadoutStrip>
          {KIT_STAT_LABELS.map((label) => (
            <Stat key={label} label={label} value={values[label]} />
          ))}
        </ReadoutStrip>

        <Panel title="Kits" meta={`${kits.length} KIT${kits.length === 1 ? '' : 'S'}`} flush>
          {kits.length === 0 ? (
            <EmptyState code="NO KITS" title="No kits configured yet." />
          ) : (
            <Rows>
              {kits.map((kit) => (
                <Row
                  key={kit.name}
                  status={kit.enabled ? 'enabled' : 'disabled'}
                  className="grid-cols-1 items-center gap-2 sm:grid-cols-[auto_minmax(0,1fr)_auto] sm:gap-4"
                >
                  <Phase status={kit.enabled ? 'enabled' : 'disabled'} compact />
                  <span className="min-w-0">
                    <span className="font-semibold text-ink">{kit.displayName}</span>
                    {kit.displayName !== kit.name && <Callsign className="ml-2 text-[12px] text-ink-2">{kit.name}</Callsign>}
                  </span>
                  <span className="readout flex flex-wrap items-center gap-x-3 gap-y-1 text-ink-2">
                    <span>{kit.itemCount} ITEMS</span>
                    <span>{kit.cooldownDisplay}</span>
                    {kit.permission && <span className="slug normal-case">{kit.permission}</span>}
                  </span>
                </Row>
              ))}
            </Rows>
          )}
        </Panel>
      </div>
    </DashboardLayout>
  );
}
