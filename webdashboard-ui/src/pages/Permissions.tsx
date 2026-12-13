import { useEffect, useState, type FormEvent } from 'react';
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
  Notice,
  Panel,
  PlayerHead,
  Presence,
  Row,
  Rows,
  SubmitButton,
  Well,
} from '../components/ui';
import { useAuth } from '../lib/auth';
import { useToast } from '../lib/toast';
import * as mcApi from '../lib/mcApi';
import type { PermissionGroup, PermissionOverview, PermissionUser, PermissionUserLookupResult, PermissionNodeCategory } from '../types';

/**
 * Ported from the external dashboard's Pages/Dashboard/Permissions.tsx: the largest page in
 * scope (~20+ Inertia call sites). `router.get/post/put/delete()`/`useForm()` all became plain
 * mcApi calls followed by a shared `refresh()` (re-fetches overview/groups/users/aliases:
 * there's no page-prop partial-reload equivalent here, so every mutation just re-pulls
 * everything, same cost as Inertia's own `only: [...]` partial reload in practice since these
 * are all cheap mod-side reads). `usePage().props.auth` became `useAuth().isAdmin`. Toasts are
 * only shown for the "big" explicit actions (create/delete/rename group, create/delete alias,
 * reload); the frequent inline edits (prefix/suffix/priority-on-blur, permission add/remove,
 * group assignment) only toast on failure, matching the original's low-noise feel (those never
 * flashed a message in the Laravel version either).
 */

function NodeInput({
  value,
  onChange,
  placeholder,
  id,
  ariaLabel,
}: {
  value: string;
  onChange: (v: string) => void;
  placeholder: string;
  id?: string;
  ariaLabel?: string;
}) {
  return (
    <input
      id={id}
      list="permission-node-catalog"
      value={value}
      onChange={(e) => onChange(e.target.value)}
      placeholder={placeholder}
      aria-label={ariaLabel}
      className="field field--sm min-w-0 flex-1 font-mono"
    />
  );
}

/**
 * Renders a flat node list clustered under the nodeCatalog's category headings: anything not
 * found in the catalog (a node from an addon plugin, a typo, ...) still shows under "Other"
 * rather than being silently dropped. Much easier to scan than one long wrapped line of raw
 * strings once a group/user has more than a handful of nodes.
 */
function PermissionPills({
  permissions,
  catalog,
  onRemove,
}: {
  permissions: string[];
  catalog: PermissionNodeCategory[];
  onRemove?: (node: string) => void;
}) {
  if (permissions.length === 0) {
    return <p className="text-[13px] text-ink-2">No individual permissions set.</p>;
  }

  const nodeInfo = new Map<string, { description: string; category: string }>();
  catalog.forEach((cat) => {
    cat.permissions.forEach((p) => {
      nodeInfo.set(p.node, { description: p.description, category: cat.category });
    });
  });

  const grouped = new Map<string, string[]>();
  permissions.forEach((p) => {
    const category = nodeInfo.get(p)?.category ?? 'Other';
    if (!grouped.has(category)) grouped.set(category, []);
    grouped.get(category)!.push(p);
  });

  return (
    <div className="flex flex-col gap-3">
      {Array.from(grouped.entries()).map(([category, nodes]) => (
        <div key={category}>
          <div className="mb-1.5 flex items-baseline gap-2 text-[13px] font-semibold text-ink-2">
            {category}
            <span className="readout font-normal">{nodes.length}</span>
          </div>
          <ul className="flex flex-wrap gap-2">
            {nodes.map((p) => (
              <li
                key={p}
                title={nodeInfo.get(p)?.description}
                className="inline-flex min-h-[28px] items-center gap-1 rounded-xs border border-rule-strong bg-bg-deep pl-2 font-mono text-[12px] text-ink"
              >
                <span className={onRemove ? '' : 'pr-2'}>{p}</span>
                {onRemove && (
                  <button
                    type="button"
                    onClick={() => onRemove(p)}
                    aria-label={`Remove ${p}`}
                    className="relative flex h-7 w-7 items-center justify-center border-l border-rule text-danger transition-colors hover:bg-panel-2 after:absolute after:inset-x-0 after:-inset-y-2 after:content-['']"
                  >
                    <span aria-hidden="true">&times;</span>
                  </button>
                )}
              </li>
            ))}
          </ul>
        </div>
      ))}
    </div>
  );
}

function Chevron({ open }: { open: boolean }) {
  return (
    <span className="mono w-3 shrink-0 text-ink-2" aria-hidden="true">
      {open ? '▾' : '▸'}
    </span>
  );
}

export default function Permissions() {
  const { isAdmin, can } = useAuth();
  const { showToast } = useToast();

  const [overview, setOverview] = useState<PermissionOverview | null>(null);
  const [groups, setGroups] = useState<PermissionGroup[]>([]);
  const [users, setUsers] = useState<PermissionUser[]>([]);
  const [aliases, setAliases] = useState<Record<string, string>>({});
  const [nodeCatalog, setNodeCatalog] = useState<PermissionNodeCategory[]>([]);
  const [loading, setLoading] = useState(true);

  const [newPerm, setNewPerm] = useState<Record<string, string>>({});
  const [renaming, setRenaming] = useState<Record<string, string>>({});
  const [editingInherits, setEditingInherits] = useState<Record<string, boolean>>({});
  const [expandedGroups, setExpandedGroups] = useState<Record<string, boolean>>({});
  const [expandedUsers, setExpandedUsers] = useState<Record<string, boolean>>({});
  const [lookupInput, setLookupInput] = useState('');
  const [lookupQuery, setLookupQuery] = useState<string | null>(null);
  const [lookupResult, setLookupResult] = useState<PermissionUserLookupResult | null>(null);

  const [groupName, setGroupName] = useState('');
  const [groupPrefix, setGroupPrefix] = useState('');
  const [groupSuffix, setGroupSuffix] = useState('');
  const [groupIsDefault, setGroupIsDefault] = useState(false);
  const [groupPriority, setGroupPriority] = useState(0);
  const [groupSubmitting, setGroupSubmitting] = useState(false);

  const [aliasName, setAliasName] = useState('');
  const [aliasCanonical, setAliasCanonical] = useState('');
  const [aliasSubmitting, setAliasSubmitting] = useState(false);

  const refresh = () => {
    Promise.all([mcApi.permissionOverview(), mcApi.permissionGroups(), mcApi.permissionUsers(), mcApi.permissionAliases(), mcApi.permissionNodeCatalog()])
      .then(([o, g, u, a, cat]) => {
        setOverview(o);
        setGroups(g);
        setUsers(u);
        setAliases(a);
        setNodeCatalog(cat);
      })
      .finally(() => setLoading(false));
  };

  useEffect(refresh, []);

  const withErrorToast = async (action: () => Promise<unknown>, fallback: string) => {
    try {
      await action();
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : fallback, true);
    }
  };

  const createGroup = async (e: FormEvent) => {
    e.preventDefault();
    if (!groupName.trim()) return;
    setGroupSubmitting(true);
    try {
      await mcApi.createPermissionGroup(groupName.trim(), groupPrefix, groupSuffix, groupIsDefault, groupPriority);
      showToast(`Created group '${groupName.trim()}'.`);
      setGroupName('');
      setGroupPrefix('');
      setGroupSuffix('');
      setGroupIsDefault(false);
      setGroupPriority(0);
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Create failed.', true);
    } finally {
      setGroupSubmitting(false);
    }
  };

  const deleteGroup = async (name: string) => {
    if (!confirm(`Delete group '${name}'?`)) return;
    try {
      await mcApi.deletePermissionGroup(name);
      showToast(`Deleted group '${name}'.`);
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Delete failed.', true);
    }
  };

  const toggleGroupExpanded = (name: string) => setExpandedGroups((s) => ({ ...s, [name]: !s[name] }));
  const toggleUserExpanded = (username: string) => setExpandedUsers((s) => ({ ...s, [username]: !s[username] }));

  const startRename = (name: string) => setRenaming((s) => ({ ...s, [name]: name }));
  const cancelRename = (name: string) =>
    setRenaming((s) => {
      const next = { ...s };
      delete next[name];
      return next;
    });
  const submitRename = async (name: string) => {
    const newName = (renaming[name] ?? '').trim();
    if (!newName || newName === name) {
      cancelRename(name);
      return;
    }
    try {
      await mcApi.renamePermissionGroup(name, newName);
      showToast(`Renamed to '${newName}'.`);
      cancelRename(name);
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Rename failed.', true);
    }
  };

  const setGroupField = (name: string, field: 'prefix' | 'suffix' | 'priority' | 'isDefault', value: string | number | boolean) =>
    withErrorToast(() => mcApi.updatePermissionGroup(name, { [field]: value }), 'Update failed.');

  const toggleInherit = (group: PermissionGroup, parent: string) => {
    const current = new Set(group.inherits);
    if (current.has(parent)) current.delete(parent);
    else current.add(parent);
    return withErrorToast(() => mcApi.updatePermissionGroup(group.name, { inherits: Array.from(current) }), 'Update failed.');
  };

  const addGroupPermission = async (group: string) => {
    const permission = newPerm[`group:${group}`];
    if (!permission) return;
    try {
      await mcApi.addGroupPermission(group, permission);
      setNewPerm((s) => ({ ...s, [`group:${group}`]: '' }));
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Add failed.', true);
    }
  };

  const removeGroupPermission = (group: string, permission: string) =>
    withErrorToast(() => mcApi.removeGroupPermission(group, permission), 'Remove failed.');

  const addUserPermission = async (username: string) => {
    const permission = newPerm[`user:${username}`];
    if (!permission) return;
    try {
      await mcApi.addUserPermission(username, permission);
      setNewPerm((s) => ({ ...s, [`user:${username}`]: '' }));
      refresh();
      if (lookupResult?.username === username) {
        setLookupResult(await mcApi.permissionUserLookup(username));
      }
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Add failed.', true);
    }
  };

  const removeUserPermission = async (username: string, permission: string) => {
    try {
      await mcApi.removeUserPermission(username, permission);
      refresh();
      if (lookupResult?.username === username) {
        setLookupResult(await mcApi.permissionUserLookup(username));
      }
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Remove failed.', true);
    }
  };

  const setUserGroup = async (username: string, group: string) => {
    try {
      await mcApi.setUserGroup(username, group);
      refresh();
      if (lookupResult?.username === username) {
        setLookupResult(await mcApi.permissionUserLookup(username));
      }
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Update failed.', true);
    }
  };

  const runLookup = async (e: FormEvent) => {
    e.preventDefault();
    const q = lookupInput.trim();
    if (!q) return;
    setLookupQuery(q);
    try {
      setLookupResult(await mcApi.permissionUserLookup(q));
    } catch (err) {
      setLookupResult({ success: false, message: err instanceof Error ? err.message : 'Lookup failed.' });
    }
  };

  const createAlias = async (e: FormEvent) => {
    e.preventDefault();
    if (!aliasName.trim() || !aliasCanonical.trim()) return;
    setAliasSubmitting(true);
    try {
      await mcApi.addPermissionAlias(aliasName.trim(), aliasCanonical.trim());
      showToast(`Added alias '${aliasName.trim()}'.`);
      setAliasName('');
      setAliasCanonical('');
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Add failed.', true);
    } finally {
      setAliasSubmitting(false);
    }
  };

  const deleteAlias = async (alias: string) => {
    try {
      await mcApi.removePermissionAlias(alias);
      showToast(`Deleted alias '${alias}'.`);
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Delete failed.', true);
    }
  };

  const reload = async () => {
    try {
      await mcApi.reloadPermissions();
      showToast('Reloaded permissions from disk.');
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Reload failed.', true);
    }
  };

  if (loading || !overview) {
    return (
      <DashboardLayout>
        <PageHeading title="Permissions" />
        <Acquiring lines={3} className="max-w-[720px]" />
      </DashboardLayout>
    );
  }

  const canManage = isAdmin || can('permissions', true);
  const inputClass = 'field font-mono';

  return (
    <DashboardLayout>
      <datalist id="permission-node-catalog">
        {nodeCatalog.flatMap((cat) =>
          cat.permissions.map((p) => (
            <option key={p.node} value={p.node}>
              {p.description}
            </option>
          )),
        )}
      </datalist>

      <PageHeading
        title="Permissions"
        subtitle={`${overview.systemType} · ${overview.totalGroups} groups · ${overview.totalUsers} online users${
          overview.usingExternal ? ' · management disabled while an external permission plugin is active' : ''
        }`}
        action={
          canManage &&
          !overview.usingExternal && (
            <Button size="sm" onClick={reload}>
              Reload
            </Button>
          )
        }
      />

      {!overview.usingExternal && (
        <div className="flex flex-col gap-12">
          <div className={canManage ? 'grid gap-12 lg:grid-cols-[minmax(0,1fr)_340px]' : ''}>
            <Panel title="Groups" meta={`${groups.length} GROUP${groups.length === 1 ? '' : 'S'}`} flush>
              {groups.length === 0 ? (
                <EmptyState code="NO GROUPS" title="No groups configured." />
              ) : (
                <Rows>
                  {groups.map((g) => {
                    const open = !!expandedGroups[g.name];
                    const permCount = (g.permissions ?? []).length;
                    return (
                      <Row key={g.name} current={open} className="block p-0">
                        <button
                          type="button"
                          onClick={() => toggleGroupExpanded(g.name)}
                          aria-expanded={open}
                          className="flex min-h-[56px] w-full flex-wrap items-center gap-x-3 gap-y-1 px-4 py-3 text-left"
                        >
                          <Chevron open={open} />
                          <Callsign>{g.name}</Callsign>
                          {g.isDefault && (
                            <span className="phase phase--compact" data-tone="info">
                              Default
                            </span>
                          )}
                          {(g.prefix || g.suffix) && (
                            <span className="mono text-[12px] text-ink-2">
                              {g.prefix}
                              {g.suffix}
                            </span>
                          )}
                          <span className="readout ml-auto flex items-center gap-3 text-ink-2">
                            <span>
                              {permCount} PERM{permCount === 1 ? '' : 'S'}
                            </span>
                            {isAdmin && <span>PRI {g.priority}</span>}
                          </span>
                        </button>

                        {open && (
                          <div className="flex flex-col gap-4 border-t border-rule px-4 pb-4 pt-3">
                            <div className="flex flex-wrap items-center gap-2">
                              {renaming[g.name] !== undefined ? (
                                <>
                                  <input
                                    value={renaming[g.name]}
                                    onChange={(e) => setRenaming((s) => ({ ...s, [g.name]: e.target.value }))}
                                    aria-label={`New name for ${g.name}`}
                                    className="field field--sm w-auto font-mono"
                                    autoFocus
                                  />
                                  <Button variant="primary" size="sm" onClick={() => submitRename(g.name)}>
                                    Save
                                  </Button>
                                  <Button size="sm" onClick={() => cancelRename(g.name)}>
                                    Cancel
                                  </Button>
                                </>
                              ) : (
                                canManage && (
                                  <Button variant="ghost" size="sm" onClick={() => startRename(g.name)}>
                                    Rename group
                                  </Button>
                                )
                              )}
                              {canManage && (
                                <Button variant="danger" size="sm" onClick={() => deleteGroup(g.name)} className="ml-auto">
                                  Delete group
                                </Button>
                              )}
                            </div>

                            {canManage && (
                              <Well className="flex flex-wrap items-end gap-4 text-[13px]">
                                <label className="flex flex-col gap-1">
                                  <span className="field-label">Prefix</span>
                                  <input
                                    defaultValue={g.prefix}
                                    onBlur={(e) => {
                                      if (e.target.value !== g.prefix) setGroupField(g.name, 'prefix', e.target.value);
                                    }}
                                    className="field field--sm w-28 font-mono"
                                  />
                                </label>
                                <label className="flex flex-col gap-1">
                                  <span className="field-label">Suffix</span>
                                  <input
                                    defaultValue={g.suffix}
                                    onBlur={(e) => {
                                      if (e.target.value !== g.suffix) setGroupField(g.name, 'suffix', e.target.value);
                                    }}
                                    className="field field--sm w-28 font-mono"
                                  />
                                </label>
                                <label className="flex flex-col gap-1">
                                  <span className="field-label">Priority</span>
                                  <input
                                    type="number"
                                    defaultValue={g.priority}
                                    onBlur={(e) => {
                                      const v = parseInt(e.target.value, 10);
                                      if (!Number.isNaN(v) && v !== g.priority) setGroupField(g.name, 'priority', v);
                                    }}
                                    className="field field--sm w-24 font-mono"
                                  />
                                </label>
                                <label className="flex min-h-[40px] items-center gap-2">
                                  <input
                                    type="checkbox"
                                    defaultChecked={g.isDefault}
                                    onChange={(e) => {
                                      if (e.target.checked) setGroupField(g.name, 'isDefault', true);
                                      else e.target.checked = true;
                                    }}
                                  />
                                  Default group
                                </label>
                                <Button
                                  variant="ghost"
                                  size="sm"
                                  aria-expanded={!!editingInherits[g.name]}
                                  onClick={() => setEditingInherits((s) => ({ ...s, [g.name]: !s[g.name] }))}
                                >
                                  Inherits <span className="readout">({g.inherits.length})</span>
                                </Button>
                              </Well>
                            )}

                            {editingInherits[g.name] && (
                              <div role="group" aria-label={`Groups ${g.name} inherits from`}>
                                <FieldHead label="Inherits from" />
                                {groups.length <= 1 ? (
                                  <p className="text-[13px] text-ink-2">No other groups to inherit from.</p>
                                ) : (
                                  <div className="option-well">
                                    {groups
                                      .filter((other) => other.name !== g.name)
                                      .map((other) => (
                                        <label key={other.name}>
                                          <input
                                            type="checkbox"
                                            checked={g.inherits.includes(other.name)}
                                            onChange={() => toggleInherit(g, other.name)}
                                          />
                                          <span className="mono text-[13px]">{other.name}</span>
                                        </label>
                                      ))}
                                  </div>
                                )}
                              </div>
                            )}

                            <PermissionPills
                              permissions={g.permissions ?? []}
                              catalog={nodeCatalog}
                              onRemove={canManage ? (p) => removeGroupPermission(g.name, p) : undefined}
                            />
                            {canManage && (
                              <div className="flex gap-2">
                                <NodeInput
                                  value={newPerm[`group:${g.name}`] ?? ''}
                                  onChange={(v) => setNewPerm((s) => ({ ...s, [`group:${g.name}`]: v }))}
                                  placeholder="neoessentials.node"
                                  ariaLabel={`Permission node to add to ${g.name}`}
                                />
                                <Button size="sm" onClick={() => addGroupPermission(g.name)}>
                                  Add
                                </Button>
                              </div>
                            )}
                          </div>
                        )}
                      </Row>
                    );
                  })}
                </Rows>
              )}
            </Panel>

            {canManage && (
              <Instrument label="NEW GROUP" title="Create group" className="h-fit">
                <form onSubmit={createGroup} className="flex flex-col gap-5">
                  <FormField label="Name" htmlFor="perm-group-name">
                    <input id="perm-group-name" value={groupName} onChange={(e) => setGroupName(e.target.value)} className={inputClass} />
                  </FormField>
                  <FormField label="Prefix" htmlFor="perm-group-prefix">
                    <input id="perm-group-prefix" value={groupPrefix} onChange={(e) => setGroupPrefix(e.target.value)} className={inputClass} />
                  </FormField>
                  <FormField label="Suffix" htmlFor="perm-group-suffix">
                    <input id="perm-group-suffix" value={groupSuffix} onChange={(e) => setGroupSuffix(e.target.value)} className={inputClass} />
                  </FormField>
                  <FormField label="Priority" htmlFor="perm-group-priority">
                    <input
                      id="perm-group-priority"
                      type="number"
                      value={groupPriority}
                      onChange={(e) => setGroupPriority(parseInt(e.target.value, 10) || 0)}
                      className={inputClass}
                    />
                  </FormField>
                  <div className="option-well">
                    <label>
                      <input type="checkbox" checked={groupIsDefault} onChange={(e) => setGroupIsDefault(e.target.checked)} />
                      Make default group
                    </label>
                  </div>
                  <div>
                    <SubmitButton pending={groupSubmitting} pendingLabel="Creating">
                      Create
                    </SubmitButton>
                  </div>
                </form>
              </Instrument>
            )}
          </div>

          <Panel title="Online users" meta={`${users.length} ONLINE`} flush>
            {users.length === 0 ? (
              <EmptyState code="NO PLAYERS" title="No players online." />
            ) : (
              <Rows>
                {users.map((u) => {
                  const open = !!expandedUsers[u.username];
                  const permCount = (u.permissions ?? []).length;
                  return (
                    <Row key={u.username} current={open} className="block p-0">
                      <button
                        type="button"
                        onClick={() => toggleUserExpanded(u.username)}
                        aria-expanded={open}
                        className="flex min-h-[56px] w-full flex-wrap items-center gap-x-3 gap-y-1 px-4 py-3 text-left"
                      >
                        <Chevron open={open} />
                        <PlayerHead uuid={u.uuid} name={u.username} size={20} />
                        <Callsign>{u.username}</Callsign>
                        <span className="readout ml-auto flex items-center gap-3 text-ink-2">
                          <span>
                            {permCount} PERM{permCount === 1 ? '' : 'S'}
                          </span>
                          <span className="slug">{u.group}</span>
                        </span>
                      </button>

                      {open && (
                        <div className="flex flex-col gap-4 border-t border-rule px-4 pb-4 pt-3">
                          {canManage && (
                            <label className="flex flex-wrap items-center gap-3 text-[13px]">
                              <span className="field-label">Group</span>
                              <select
                                value={u.group}
                                onChange={(e) => setUserGroup(u.username, e.target.value)}
                                className="field field--sm w-auto font-mono"
                              >
                                {groups.map((g) => (
                                  <option key={g.name} value={g.name}>{g.name}</option>
                                ))}
                              </select>
                            </label>
                          )}
                          <PermissionPills
                            permissions={u.permissions ?? []}
                            catalog={nodeCatalog}
                            onRemove={canManage ? (p) => removeUserPermission(u.username, p) : undefined}
                          />
                          {canManage && (
                            <div className="flex gap-2">
                              <NodeInput
                                value={newPerm[`user:${u.username}`] ?? ''}
                                onChange={(v) => setNewPerm((s) => ({ ...s, [`user:${u.username}`]: v }))}
                                placeholder="neoessentials.node"
                                ariaLabel={`Permission node to add to ${u.username}`}
                              />
                              <Button size="sm" onClick={() => addUserPermission(u.username)}>
                                Add
                              </Button>
                            </div>
                          )}
                        </div>
                      )}
                    </Row>
                  );
                })}
              </Rows>
            )}
          </Panel>

          {canManage && (
            <Instrument label="PLAYER LOOKUP" title="Manage another player">
              <div className="flex flex-col gap-5">
                <form onSubmit={runLookup} className="flex gap-2">
                  <input
                    value={lookupInput}
                    onChange={(e) => setLookupInput(e.target.value)}
                    placeholder="Username (online or offline)"
                    aria-label="Username (online or offline)"
                    className="field min-w-0 flex-1 font-mono"
                  />
                  <Button type="submit">Look up</Button>
                </form>

                {lookupQuery &&
                  (!lookupResult?.success ? (
                    <Notice tone="err" code="NO MATCH">
                      {lookupResult?.message ?? `Could not find a player named '${lookupQuery}'.`}
                    </Notice>
                  ) : (
                    <div className="flex flex-col gap-4 border-t border-rule pt-4">
                      <div className="flex flex-wrap items-center gap-3">
                        {lookupResult.uuid && <PlayerHead uuid={lookupResult.uuid} name={lookupResult.username} size={20} />}
                        <Callsign>{lookupResult.username}</Callsign>
                        <Presence online={!!lookupResult.online} />
                        <select
                          value={lookupResult.group}
                          onChange={(e) => setUserGroup(lookupResult.username!, e.target.value)}
                          aria-label={`Group for ${lookupResult.username}`}
                          className="field field--sm w-auto font-mono"
                        >
                          {groups.map((g) => (
                            <option key={g.name} value={g.name}>
                              {g.name}
                            </option>
                          ))}
                        </select>
                      </div>
                      <PermissionPills
                        permissions={lookupResult.permissions ?? []}
                        catalog={nodeCatalog}
                        onRemove={(p) => removeUserPermission(lookupResult.username!, p)}
                      />
                      <div className="flex gap-2">
                        <NodeInput
                          value={newPerm[`user:${lookupResult.username}`] ?? ''}
                          onChange={(v) => setNewPerm((s) => ({ ...s, [`user:${lookupResult.username}`]: v }))}
                          placeholder="neoessentials.node"
                          ariaLabel={`Permission node to add to ${lookupResult.username}`}
                        />
                        <Button size="sm" onClick={() => addUserPermission(lookupResult.username!)}>
                          Add
                        </Button>
                      </div>
                    </div>
                  ))}
              </div>
            </Instrument>
          )}

          <div className={canManage ? 'grid gap-12 lg:grid-cols-[minmax(0,1fr)_340px]' : ''}>
            <Panel
              title="Permission aliases"
              meta={`${Object.keys(aliases).length} ALIAS${Object.keys(aliases).length === 1 ? '' : 'ES'}`}
              flush
            >
              {Object.entries(aliases).length === 0 ? (
                <EmptyState code="NO ALIASES" title="No aliases configured." />
              ) : (
                <Rows>
                  {Object.entries(aliases).map(([alias, canonical]) => (
                    <Row key={alias} className="grid-cols-[minmax(0,1fr)_auto] items-center gap-3">
                      <span className="mono min-w-0 break-all text-[13px]">
                        <span className="font-semibold text-ink">{alias}</span> <span className="text-ink-2">&rarr;</span> {canonical}
                      </span>
                      {canManage && (
                        <Button variant="danger" size="sm" onClick={() => deleteAlias(alias)}>
                          Delete
                        </Button>
                      )}
                    </Row>
                  ))}
                </Rows>
              )}
            </Panel>

            {canManage && (
              <Instrument label="NEW ALIAS" title="Add alias" className="h-fit">
                <form onSubmit={createAlias} className="flex flex-col gap-5">
                  <FormField label="Alias" htmlFor="perm-alias-name">
                    <input id="perm-alias-name" value={aliasName} onChange={(e) => setAliasName(e.target.value)} className={inputClass} />
                  </FormField>
                  <FormField label="Canonical node" htmlFor="perm-alias-canonical">
                    <div className="flex">
                      <NodeInput id="perm-alias-canonical" value={aliasCanonical} onChange={setAliasCanonical} placeholder="" />
                    </div>
                  </FormField>
                  <div>
                    <SubmitButton variant="secondary" pending={aliasSubmitting} pendingLabel="Adding">
                      Add
                    </SubmitButton>
                  </div>
                </form>
              </Instrument>
            )}
          </div>
        </div>
      )}
    </DashboardLayout>
  );
}
