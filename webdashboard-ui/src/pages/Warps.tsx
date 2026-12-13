import { useEffect, useState, type FormEvent } from 'react';
import DashboardLayout from '../layouts/DashboardLayout';
import PageHeading from '../components/Dashboard/PageHeading';
import {
  Acquiring,
  Button,
  Callsign,
  Coords,
  EmptyState,
  FormField,
  Instrument,
  Panel,
  Row,
  Rows,
  SubmitButton,
  SwitchBank,
} from '../components/ui';
import { useToast } from '../lib/toast';
import * as mcApi from '../lib/mcApi';
import type { PlayerWarpGroup } from '../lib/mcApi';
import type { Warp } from '../types';

/** Ported from the external dashboard's Pages/Dashboard/Warps.tsx: useForm()/router.delete()
 * became plain useState + mcApi calls; window.confirm() kept as-is (no framework dependency). */

export default function Warps() {
  const { showToast } = useToast();
  const [tab, setTab] = useState<'server' | 'player'>('server');
  const [warps, setWarps] = useState<Warp[]>([]);
  const [loading, setLoading] = useState(true);
  const [name, setName] = useState('');
  const [world, setWorld] = useState('minecraft:overworld');
  const [x, setX] = useState('');
  const [y, setY] = useState('');
  const [z, setZ] = useState('');
  const [submitting, setSubmitting] = useState(false);

  const [playerWarps, setPlayerWarps] = useState<PlayerWarpGroup[]>([]);
  const [playerWarpsLoaded, setPlayerWarpsLoaded] = useState(false);
  const [playerWarpsLoading, setPlayerWarpsLoading] = useState(false);
  const [expanded, setExpanded] = useState<Set<string>>(new Set());

  const refresh = () => {
    mcApi.warps().then(setWarps).finally(() => setLoading(false));
  };

  const refreshPlayerWarps = () => {
    setPlayerWarpsLoading(true);
    mcApi
      .playerWarps()
      .then(setPlayerWarps)
      .finally(() => {
        setPlayerWarpsLoading(false);
        setPlayerWarpsLoaded(true);
      });
  };

  useEffect(refresh, []);

  useEffect(() => {
    if (tab === 'player' && !playerWarpsLoaded) refreshPlayerWarps();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [tab]);

  const toggleExpanded = (uuid: string) => {
    setExpanded((prev) => {
      const next = new Set(prev);
      if (next.has(uuid)) next.delete(uuid);
      else next.add(uuid);
      return next;
    });
  };

  const destroyPlayerWarp = async (uuid: string, warpName: string, ownerName: string) => {
    if (!confirm(`Delete ${ownerName}'s warp '${warpName}'?`)) return;
    try {
      await mcApi.deletePlayerWarp(uuid, warpName);
      showToast(`Deleted ${ownerName}'s warp '${warpName}'.`);
      refreshPlayerWarps();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Could not delete player warp.', true);
    }
  };

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!name.trim()) return;
    // Number('') is 0, not NaN: without this check, tabbing past a blank X/Y/Z field
    // silently creates the warp at (0,0,0) instead of erroring or prompting.
    if (x.trim() === '' || y.trim() === '' || z.trim() === '') {
      showToast('X, Y, and Z coordinates are required.', true);
      return;
    }
    setSubmitting(true);
    try {
      await mcApi.createWarp(name.trim(), { world, x: Number(x), y: Number(y), z: Number(z) });
      showToast(`Created warp '${name.trim()}'.`);
      setName('');
      setX('');
      setY('');
      setZ('');
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Could not create warp.', true);
    } finally {
      setSubmitting(false);
    }
  };

  const destroy = async (warpName: string) => {
    if (!confirm(`Delete warp '${warpName}'?`)) return;
    try {
      await mcApi.deleteWarp(warpName);
      showToast(`Deleted warp '${warpName}'.`);
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Could not delete warp.', true);
    }
  };

  if (loading) {
    return (
      <DashboardLayout>
        <PageHeading title="Warps" />
        <Acquiring lines={3} className="max-w-[720px]" />
      </DashboardLayout>
    );
  }

  const inputClass = 'field font-mono';

  return (
    <DashboardLayout>
      <PageHeading
        title="Warps"
        count={tab === 'server' ? warps.length : playerWarps.length}
        subtitle="Named teleport points on the server."
      >
        <SwitchBank<'server' | 'player'>
          label="Warp type"
          value={tab}
          onChange={setTab}
          options={[
            { value: 'server', label: 'Server warps' },
            { value: 'player', label: 'Player warps' },
          ]}
        />
      </PageHeading>

      {tab === 'server' ? (
        <div className="grid gap-12 lg:grid-cols-[minmax(0,1fr)_340px]">
          <Panel title="Server warps" meta={`${warps.length} WARP${warps.length === 1 ? '' : 'S'}`} flush>
            {warps.length === 0 ? (
              <EmptyState code="NO WARPS" title="No warps yet." />
            ) : (
              <Rows>
                {warps.map((warp) => (
                  <Row key={warp.name} className="grid-cols-[minmax(0,1fr)_auto] items-center gap-x-4 gap-y-1 md:grid-cols-[minmax(0,1fr)_auto_auto_auto]">
                    <Callsign className="min-w-0 truncate">{warp.name}</Callsign>
                    <Coords x={warp.x} y={warp.y} z={warp.z} dimension={warp.dimension} className="text-ink-2 max-md:col-start-1 max-md:row-start-2" />
                    <span className="text-[13px] text-ink-2 max-md:col-start-1 max-md:row-start-3">by {warp.createdBy}</span>
                    <Button variant="danger" size="sm" onClick={() => destroy(warp.name)} className="max-md:col-start-2 max-md:row-start-1">
                      Delete
                    </Button>
                  </Row>
                ))}
              </Rows>
            )}
          </Panel>

          <Instrument label="NEW WARP" title="Create warp" className="h-fit">
            <form onSubmit={submit} className="flex flex-col gap-5">
              <FormField label="Name" htmlFor="warp-name">
                <input id="warp-name" value={name} onChange={(e) => setName(e.target.value)} className={inputClass} />
              </FormField>

              <FormField label="World" htmlFor="warp-world">
                <input id="warp-world" value={world} onChange={(e) => setWorld(e.target.value)} className={inputClass} />
              </FormField>

              <div className="grid grid-cols-3 gap-2">
                <FormField label="X" htmlFor="warp-x">
                  <input id="warp-x" type="number" value={x} onChange={(e) => setX(e.target.value)} className={inputClass} />
                </FormField>
                <FormField label="Y" htmlFor="warp-y">
                  <input id="warp-y" type="number" value={y} onChange={(e) => setY(e.target.value)} className={inputClass} />
                </FormField>
                <FormField label="Z" htmlFor="warp-z">
                  <input id="warp-z" type="number" value={z} onChange={(e) => setZ(e.target.value)} className={inputClass} />
                </FormField>
              </div>

              <div>
                <SubmitButton pending={submitting} pendingLabel="Creating">
                  Create
                </SubmitButton>
              </div>
            </form>
          </Instrument>
        </div>
      ) : (
        <Panel
          title="Player warps"
          meta={`${playerWarps.length} PLAYER${playerWarps.length === 1 ? '' : 'S'} WITH WARPS`}
          flush
        >
          {playerWarpsLoading && <Acquiring lines={3} className="max-w-[720px] pt-4" />}
          {!playerWarpsLoading && playerWarps.length === 0 && (
            <EmptyState code="NO WARPS" title="No players have created warps yet." />
          )}
          {!playerWarpsLoading && playerWarps.length > 0 && (
            <Rows>
              {playerWarps.map((group) => {
                const isOpen = expanded.has(group.uuid);
                return (
                  <Row key={group.uuid} current={isOpen} className="block p-0">
                    <button
                      type="button"
                      onClick={() => toggleExpanded(group.uuid)}
                      aria-expanded={isOpen}
                      className="flex min-h-[56px] w-full items-center gap-3 px-4 py-3 text-left"
                    >
                      <span className="mono w-3 text-ink-2" aria-hidden="true">
                        {isOpen ? '▾' : '▸'}
                      </span>
                      <Callsign className="flex-1">{group.name}</Callsign>
                      <span className="readout text-ink-2">
                        {group.warpCount} WARP{group.warpCount === 1 ? '' : 'S'}
                      </span>
                    </button>

                    {isOpen && (
                      <ul className="border-t border-rule bg-bg-deep">
                        {group.warps.map((warp) => (
                          <li
                            key={warp.name}
                            className="grid grid-cols-[minmax(0,1fr)_auto] items-center gap-x-4 gap-y-1 border-b border-rule py-2 pl-10 pr-4 last:border-b-0 md:grid-cols-[minmax(0,1fr)_auto_auto_auto]"
                          >
                            <Callsign className="min-w-0 truncate">{warp.name}</Callsign>
                            <Coords x={warp.x} y={warp.y} z={warp.z} dimension={warp.world} className="text-ink-2 max-md:col-start-1 max-md:row-start-2" />
                            <span className="readout text-ink-2 max-md:col-start-1 max-md:row-start-3">
                              {new Date(warp.timestamp).toLocaleDateString()}
                            </span>
                            <Button
                              variant="danger"
                              size="sm"
                              onClick={() => destroyPlayerWarp(group.uuid, warp.name, group.name)}
                              className="max-md:col-start-2 max-md:row-start-1"
                            >
                              Delete
                            </Button>
                          </li>
                        ))}
                      </ul>
                    )}
                  </Row>
                );
              })}
            </Rows>
          )}
        </Panel>
      )}
    </DashboardLayout>
  );
}
