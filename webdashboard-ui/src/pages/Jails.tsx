import { useEffect, useState, type FormEvent } from 'react';
import DashboardLayout from '../layouts/DashboardLayout';
import PageHeading from '../components/Dashboard/PageHeading';
import {
  Acquiring,
  Button,
  Callsign,
  Coords,
  EmptyState,
  FieldHead,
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
import type { JailLocation, JailShape } from '../types';
import type { ServerWorld } from '../lib/mcApi';

function formatDate(ms: number) {
  return ms ? new Date(ms).toLocaleString() : '··';
}

const SHAPE_CODE: Record<JailShape, string> = { SPHERE: 'SPH', CUBOID: 'CUB' };

export default function Jails() {
  const { showToast } = useToast();

  const [jails, setJails] = useState<JailLocation[]>([]);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState<string | null>(null);
  const [worlds, setWorlds] = useState<ServerWorld[]>([]);

  const [name, setName] = useState('');
  const [dimension, setDimension] = useState('minecraft:overworld');
  const [shape, setShape] = useState<JailShape>('SPHERE');
  const [x, setX] = useState('');
  const [y, setY] = useState('');
  const [z, setZ] = useState('');
  const [radius, setRadius] = useState('');
  const [x2, setX2] = useState('');
  const [y2, setY2] = useState('');
  const [z2, setZ2] = useState('');
  const [submitting, setSubmitting] = useState(false);

  const refresh = () => {
    setLoading(true);
    mcApi.jailLocationsDetailed().then(setJails).finally(() => setLoading(false));
  };

  useEffect(() => {
    refresh();
    mcApi.serverWorlds().then(setWorlds).catch(() => setWorlds([]));
  }, []);

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!name.trim() || x === '' || y === '' || z === '') return;
    if (shape === 'CUBOID' && (x2 === '' || y2 === '' || z2 === '')) return;
    setSubmitting(true);
    try {
      const position = { x: Number(x), y: Number(y), z: Number(z) };
      if (shape === 'CUBOID') {
        const corner2 = { x: Number(x2), y: Number(y2), z: Number(z2) };
        await mcApi.createJailLocationCuboid(name.trim(), dimension, position, corner2);
      } else {
        await mcApi.createJailLocationSphere(name.trim(), dimension, position, radius.trim() ? Number(radius) : undefined);
      }
      showToast(`Jail '${name.trim()}' created.`);
      setName('');
      setX('');
      setY('');
      setZ('');
      setRadius('');
      setX2('');
      setY2('');
      setZ2('');
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Failed to create jail.', true);
    } finally {
      setSubmitting(false);
    }
  };

  const removeJail = async (jailName: string) => {
    setBusy(jailName);
    try {
      await mcApi.removeJailLocation(jailName);
      showToast(`Jail '${jailName}' removed.`);
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Failed to remove jail.', true);
    } finally {
      setBusy(null);
    }
  };

  const inputClass = 'field font-mono';

  return (
    <DashboardLayout>
      <PageHeading
        title="Jails"
        count={jails.length}
        subtitle="Jail cells, defined by coordinates. Create one here, or in-game with /setjail and the jail wand: both write to the same store."
      />

      <div className="grid gap-12 lg:grid-cols-[minmax(0,1fr)_340px]">
        <Panel title="Jail cells" meta={`${jails.length} JAIL${jails.length === 1 ? '' : 'S'}`} flush>
          {loading && jails.length === 0 && <Acquiring lines={3} className="pt-4" />}
          {!loading && jails.length === 0 && <EmptyState code="NO JAILS" title="No jails set up yet." />}
          {jails.length > 0 && (
            <Rows>
              {jails.map((j) => (
                <Row key={j.name} status="jailed" className="grid-cols-[auto_minmax(0,1fr)] items-start gap-3 sm:grid-cols-[auto_minmax(0,1fr)_auto]">
                  <span className="slug" title={j.shape === 'CUBOID' ? 'Cuboid' : 'Sphere'}>
                    <span aria-hidden="true">{SHAPE_CODE[j.shape] ?? j.shape.slice(0, 3)}</span>
                    <span className="sr-only">{j.shape.toLowerCase()}</span>
                  </span>
                  <div className="min-w-0">
                    <Callsign>{j.name}</Callsign>
                    <div className="mt-1 flex flex-wrap items-center gap-x-2 text-ink-2">
                      <Coords x={j.position.x} y={j.position.y} z={j.position.z} dimension={j.dimension} />
                      {j.shape === 'SPHERE' && j.radius !== undefined && <span className="readout">· R {j.radius}</span>}
                      {j.shape === 'CUBOID' && j.corner1 && j.corner2 && (
                        <>
                          <span className="readout">to</span>
                          <Coords x={j.corner2.x} y={j.corner2.y} z={j.corner2.z} />
                        </>
                      )}
                    </div>
                    <p className="readout mt-1 text-ink-2">
                      Created by {j.createdBy} · {formatDate(j.createdTime)}
                    </p>
                  </div>
                  <Button
                    variant="danger"
                    size="sm"
                    onClick={() => removeJail(j.name)}
                    disabled={busy === j.name}
                    className="col-start-2 justify-self-start sm:col-start-auto sm:justify-self-end"
                  >
                    Remove
                  </Button>
                </Row>
              ))}
            </Rows>
          )}
        </Panel>

        <Instrument label="NEW JAIL" title="Create a jail" className="h-fit">
          <form onSubmit={submit} className="flex flex-col gap-5">
            <FormField label="Name" htmlFor="jail-name">
              <input id="jail-name" value={name} onChange={(e) => setName(e.target.value)} placeholder="mainjail" className={inputClass} />
            </FormField>

            <FormField label="Dimension" htmlFor="jail-dimension">
              {worlds.length > 0 ? (
                <select id="jail-dimension" value={dimension} onChange={(e) => setDimension(e.target.value)} className={inputClass}>
                  {worlds.map((w) => (
                    <option key={w.dimension} value={w.dimension}>{w.name} ({w.dimension})</option>
                  ))}
                </select>
              ) : (
                <input
                  id="jail-dimension"
                  value={dimension}
                  onChange={(e) => setDimension(e.target.value)}
                  placeholder="minecraft:overworld"
                  className={inputClass}
                />
              )}
            </FormField>

            <div>
              <FieldHead label="Shape" />
              <SwitchBank<JailShape>
                label="Jail shape"
                value={shape}
                onChange={setShape}
                options={[
                  { value: 'SPHERE', label: 'Sphere' },
                  { value: 'CUBOID', label: 'Cuboid' },
                ]}
              />
            </div>

            <div role="group" aria-labelledby="jail-pos-label">
              <FieldHead labelId="jail-pos-label" label={shape === 'SPHERE' ? 'Center (X, Y, Z)' : 'Corner 1 (X, Y, Z)'} />
              <div className="grid grid-cols-3 gap-2">
                <input value={x} onChange={(e) => setX(e.target.value)} placeholder="X" aria-label="X" className={inputClass + ' w-full'} />
                <input value={y} onChange={(e) => setY(e.target.value)} placeholder="Y" aria-label="Y" className={inputClass + ' w-full'} />
                <input value={z} onChange={(e) => setZ(e.target.value)} placeholder="Z" aria-label="Z" className={inputClass + ' w-full'} />
              </div>
            </div>

            {shape === 'SPHERE' ? (
              <FormField label="Radius (blank = server default)" htmlFor="jail-radius">
                <input id="jail-radius" value={radius} onChange={(e) => setRadius(e.target.value)} placeholder="10" className={inputClass} />
              </FormField>
            ) : (
              <div role="group" aria-labelledby="jail-corner2-label">
                <FieldHead labelId="jail-corner2-label" label="Corner 2 (X, Y, Z)" />
                <div className="grid grid-cols-3 gap-2">
                  <input value={x2} onChange={(e) => setX2(e.target.value)} placeholder="X" aria-label="Corner 2 X" className={inputClass + ' w-full'} />
                  <input value={y2} onChange={(e) => setY2(e.target.value)} placeholder="Y" aria-label="Corner 2 Y" className={inputClass + ' w-full'} />
                  <input value={z2} onChange={(e) => setZ2(e.target.value)} placeholder="Z" aria-label="Corner 2 Z" className={inputClass + ' w-full'} />
                </div>
              </div>
            )}

            <div>
              <SubmitButton pending={submitting} pendingLabel="Creating">
                Create jail
              </SubmitButton>
            </div>
          </form>
        </Instrument>
      </div>
    </DashboardLayout>
  );
}
