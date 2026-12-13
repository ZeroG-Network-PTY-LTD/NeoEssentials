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
  Phase,
  Row,
  Rows,
  SubmitButton,
} from '../components/ui';
import { useToast } from '../lib/toast';
import * as mcApi from '../lib/mcApi';
import type { Hologram, HologramStats } from '../types';

/** Ported from the external dashboard's Pages/Dashboard/Holograms.tsx: useForm()/router.*()
 * became plain useState + mcApi calls. The animation knobs (spin/hover/billboard/per-line
 * frames) aren't editable here either, same as the Laravel version: round-tripped as-is on
 * an edit so existing values survive, per that page's own original design note. */

const emptyForm = {
  id: '',
  world: 'minecraft:overworld',
  x: '',
  y: '',
  z: '',
  visible: true,
  lines: ['Line 1'],
};

export default function Holograms() {
  const { showToast } = useToast();
  const [holograms, setHolograms] = useState<Hologram[]>([]);
  const [stats, setStats] = useState<HologramStats | null>(null);
  const [loading, setLoading] = useState(true);
  const [editingId, setEditingId] = useState<string | null>(null);
  const [form, setForm] = useState(emptyForm);
  const [submitting, setSubmitting] = useState(false);

  const refresh = () => {
    Promise.all([mcApi.holograms(), mcApi.hologramStats()])
      .then(([h, s]) => {
        setHolograms(h);
        setStats(s);
      })
      .finally(() => setLoading(false));
  };

  useEffect(refresh, []);

  const startCreate = () => {
    setEditingId(null);
    setForm(emptyForm);
  };

  const startEdit = (h: Hologram) => {
    setEditingId(h.id);
    setForm({
      id: h.id,
      world: h.world,
      x: String(h.x),
      y: String(h.y),
      z: String(h.z),
      visible: h.visible,
      lines: h.lines && h.lines.length > 0 ? h.lines.map((l) => l.text) : ['Line 1'],
    });
  };

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!editingId && !form.id.trim()) return;
    // Number('') is 0, not NaN: without this check, tabbing past a blank X/Y/Z field
    // silently creates the hologram at (0,0,0) instead of erroring or prompting.
    if (form.x.trim() === '' || form.y.trim() === '' || form.z.trim() === '') {
      showToast('X, Y, and Z coordinates are required.', true);
      return;
    }
    // createHologram() overwrites any existing hologram with the same id in place (the mod
    // now despawns the old entity first, fixed earlier this session, so nothing orphans),
    // but from the user's side that's still silent data loss: an existing hologram's
    // position/text/visibility just vanishes with no warning, unlike every delete action on
    // this page which confirms first.
    if (!editingId && holograms.some((h) => h.id === form.id.trim())) {
      if (!confirm(`A hologram named '${form.id.trim()}' already exists. Replace it?`)) return;
    }
    setSubmitting(true);
    // The mod deserializes `lines` straight into a List<HologramLine> (Gson), so each entry
    // must be an object with at least a `text` field: a bare string 400s with a
    // "BEGIN_OBJECT but was STRING" Gson error. Found live against a real dev server.
    const payload = {
      world: form.world,
      x: Number(form.x),
      y: Number(form.y),
      z: Number(form.z),
      visible: form.visible,
      lines: form.lines.map((text) => ({ text })),
    };
    try {
      if (editingId) {
        await mcApi.updateHologram(editingId, payload);
        showToast(`Updated hologram '${editingId}'.`);
      } else {
        await mcApi.createHologram({ id: form.id, ...payload });
        showToast(`Created hologram '${form.id}'.`);
      }
      startCreate();
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Save failed.', true);
    } finally {
      setSubmitting(false);
    }
  };

  const destroy = async (id: string) => {
    if (!confirm(`Delete hologram '${id}'?`)) return;
    try {
      await mcApi.deleteHologram(id);
      showToast(`Deleted hologram '${id}'.`);
      if (editingId === id) startCreate();
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Delete failed.', true);
    }
  };

  const toggleVisible = async (id: string) => {
    try {
      await mcApi.toggleHologramVisibility(id);
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Toggle failed.', true);
    }
  };

  const setLine = (i: number, text: string) => {
    const lines = [...form.lines];
    lines[i] = text;
    setForm({ ...form, lines });
  };

  const addLine = () => setForm({ ...form, lines: [...form.lines, ''] });
  const removeLine = (i: number) => setForm({ ...form, lines: form.lines.filter((_, idx) => idx !== i) });

  if (loading || !stats) {
    return (
      <DashboardLayout>
        <PageHeading title="Holograms" />
        <Acquiring lines={3} className="max-w-[720px]" />
      </DashboardLayout>
    );
  }

  return (
    <DashboardLayout>
      <PageHeading
        title="Holograms"
        subtitle={`${stats.total} total · ${stats.visible} visible · ${stats.animated} animated · ${stats.shopHolograms} shop`}
      />

      <div className="grid gap-12 lg:grid-cols-[minmax(0,1fr)_340px]">
        <Panel title="Holograms" meta={`${holograms.length} HOLOGRAM${holograms.length === 1 ? '' : 'S'}`} flush>
          {holograms.length === 0 ? (
            <EmptyState code="NO HOLOGRAMS" title="No holograms yet." />
          ) : (
            <Rows>
              {holograms.map((h) => (
                <Row
                  key={h.id}
                  status={h.visible ? 'visible' : 'hidden'}
                  current={editingId === h.id}
                  className="grid-cols-[minmax(0,1fr)_auto] items-center gap-x-4 gap-y-2 xl:grid-cols-[minmax(0,1fr)_auto_auto]"
                >
                  <div className="min-w-0">
                    <Callsign className="block truncate">{h.id}</Callsign>
                    <Coords x={h.x} y={h.y} z={h.z} dimension={h.world} className="text-ink-2" />
                  </div>
                  <Phase status={h.visible ? 'visible' : 'hidden'} compact />
                  <div className="col-span-2 flex flex-wrap gap-2 xl:col-span-1">
                    <Button size="sm" onClick={() => toggleVisible(h.id)}>
                      Toggle
                    </Button>
                    <Button size="sm" onClick={() => startEdit(h)}>
                      Edit
                    </Button>
                    <Button variant="danger" size="sm" onClick={() => destroy(h.id)}>
                      Delete
                    </Button>
                  </div>
                </Row>
              ))}
            </Rows>
          )}
        </Panel>

        <Instrument
          label={editingId ? 'EDIT HOLOGRAM' : 'NEW HOLOGRAM'}
          title={editingId ? `Edit '${editingId}'` : 'Create hologram'}
          className="h-fit"
        >
          <form onSubmit={submit} className="flex flex-col gap-5">
            {!editingId && (
              <FormField label="ID" htmlFor="holo-id">
                <input
                  id="holo-id"
                  value={form.id}
                  onChange={(e) => setForm({ ...form, id: e.target.value })}
                  className="field font-mono"
                />
              </FormField>
            )}

            <FormField label="World" htmlFor="holo-world">
              <input
                id="holo-world"
                value={form.world}
                onChange={(e) => setForm({ ...form, world: e.target.value })}
                className="field font-mono"
              />
            </FormField>

            <div className="grid grid-cols-3 gap-2">
              {(['x', 'y', 'z'] as const).map((axis) => (
                <FormField key={axis} label={axis.toUpperCase()} htmlFor={`holo-${axis}`}>
                  <input
                    id={`holo-${axis}`}
                    type="number"
                    value={form[axis]}
                    onChange={(e) => setForm({ ...form, [axis]: e.target.value })}
                    className="field font-mono"
                  />
                </FormField>
              ))}
            </div>

            <div className="option-well">
              <label>
                <input
                  type="checkbox"
                  checked={form.visible}
                  onChange={(e) => setForm({ ...form, visible: e.target.checked })}
                />
                Visible
              </label>
            </div>

            <div role="group" aria-labelledby="holo-lines-label" className="flex flex-col gap-2">
              <FieldHead labelId="holo-lines-label" label="Lines" fieldId={`${form.lines.length} LN`} />
              {form.lines.map((line, i) => (
                <div key={i} className="flex gap-2">
                  <input
                    value={line}
                    onChange={(e) => setLine(i, e.target.value)}
                    aria-label={`Line ${i + 1}`}
                    className="field font-mono flex-1"
                  />
                  {form.lines.length > 1 && (
                    <Button variant="ghost" size="sm" onClick={() => removeLine(i)} aria-label={`Remove line ${i + 1}`}>
                      Remove
                    </Button>
                  )}
                </div>
              ))}
              <Button variant="ghost" size="sm" onClick={addLine} className="self-start">
                Add line
              </Button>
            </div>

            <div className="flex gap-2">
              <SubmitButton pending={submitting} pendingLabel={editingId ? 'Saving' : 'Creating'}>
                {editingId ? 'Save' : 'Create'}
              </SubmitButton>
              {editingId && (
                <Button variant="secondary" onClick={startCreate}>
                  Cancel
                </Button>
              )}
            </div>
          </form>
        </Instrument>
      </div>
    </DashboardLayout>
  );
}
