import { useEffect, useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import DashboardLayout from '../layouts/DashboardLayout';
import PageHeading from '../components/Dashboard/PageHeading';
import {
  Acquiring,
  Button,
  Callsign,
  EmptyState,
  FormField,
  Instrument,
  Notice,
  Panel,
  PlayerHead,
  Presence,
  ReadoutStrip,
  Row,
  RowArrow,
  Rows,
  Stat,
  SubmitButton,
} from '../components/ui';
import { useToast } from '../lib/toast';
import * as mcApi from '../lib/mcApi';
import type { EconomyStats, PlayerLookupResult } from '../types';

/** Ported from the external dashboard's Pages/Dashboard/Economy.tsx: useForm() became plain
 * useState + a try/catch submit; Laravel's redirect-carried flash became useToast(). */

const PAGE_SUBTITLE = 'Balances, leaderboard, distribution, and manual balance adjustments.';

export default function Economy() {
  const { showToast } = useToast();
  const [stats, setStats] = useState<EconomyStats | null>(null);
  const [loading, setLoading] = useState(true);

  const [identifier, setIdentifier] = useState('');
  const [action, setAction] = useState<'give' | 'take' | 'set'>('give');
  const [amount, setAmount] = useState('');
  const [submitting, setSubmitting] = useState(false);

  const [lookupResult, setLookupResult] = useState<PlayerLookupResult | null>(null);
  const [lookupBalance, setLookupBalance] = useState<string | null>(null);
  const [lookingUp, setLookingUp] = useState(false);

  const refresh = () => {
    mcApi.economyStats().then(setStats).finally(() => setLoading(false));
  };

  useEffect(refresh, []);

  const runLookup = async () => {
    const name = identifier.trim();
    if (!name) return;
    setLookingUp(true);
    setLookupResult(null);
    setLookupBalance(null);
    try {
      const result = await mcApi.lookupPlayer(name);
      setLookupResult(result);
      if (result.success && result.username) {
        const bal = await mcApi.getBalance(result.username);
        setLookupBalance(bal.balance);
      }
    } catch {
      setLookupResult({ success: false, message: 'Lookup failed.' });
    } finally {
      setLookingUp(false);
    }
  };

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!identifier.trim() || !amount.trim()) return;
    setSubmitting(true);
    try {
      await mcApi.economyAdjust(identifier.trim(), action, Number(amount));
      showToast(`Adjusted ${identifier.trim()}'s balance.`);
      setAmount('');
      setLookupResult(null);
      setLookupBalance(null);
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Adjustment failed.', true);
    } finally {
      setSubmitting(false);
    }
  };

  if (loading || !stats) {
    return (
      <DashboardLayout>
        <PageHeading title="Economy" subtitle={PAGE_SUBTITLE} />
        <Acquiring lines={4} className="max-w-[720px]" />
      </DashboardLayout>
    );
  }

  const distribution = stats.distribution ?? [];
  const topPlayers = stats.topPlayers ?? [];
  const maxBucket = Math.max(1, ...distribution.map((b) => b.count));

  return (
    <DashboardLayout>
      <PageHeading title="Economy" subtitle={PAGE_SUBTITLE} />

      <div className="flex flex-col gap-12">
        <ReadoutStrip>
          <Stat label="Total wealth" value={`${stats.currencySymbol}${stats.totalWealth}`} />
          <Stat label="Accounts" value={stats.accountCount} />
          <Stat
            label="Average balance"
            value={`${stats.currencySymbol}${stats.averageBalance}`}
            hint={`START ${stats.currencySymbol}${stats.startingBalance}`}
          />
        </ReadoutStrip>

        <div className="grid gap-12 lg:grid-cols-[minmax(0,1fr)_340px]">
          <Instrument label="ADJUST BALANCE" className="h-fit lg:col-start-2 lg:row-start-1">
            <div className="flex flex-col gap-5">
              <FormField label="Player UUID or username" htmlFor="eco-identifier">
                <div className="flex gap-2">
                  <input
                    id="eco-identifier"
                    value={identifier}
                    onChange={(e) => { setIdentifier(e.target.value); setLookupResult(null); setLookupBalance(null); }}
                    className="field mono min-w-0 flex-1"
                    autoComplete="off"
                    spellCheck={false}
                  />
                  <Button onClick={runLookup} disabled={!identifier.trim()} pending={lookingUp} pendingLabel="Looking">
                    Look up
                  </Button>
                </div>
              </FormField>

              {lookupResult &&
                (!lookupResult.success ? (
                  <Notice tone="err">{lookupResult.message ?? 'Player not found.'}</Notice>
                ) : (
                  <div className="well flex flex-wrap items-center gap-3">
                    <PlayerHead uuid={lookupResult.uuid} name={lookupResult.username} size={20} />
                    <Callsign>{lookupResult.username}</Callsign>
                    <Presence online={!!lookupResult.online} compact />
                    <span className="readout ml-auto text-ok">
                      {lookupBalance !== null ? `${stats.currencySymbol}${lookupBalance}` : '··'}
                    </span>
                  </div>
                ))}

              <form onSubmit={submit} className="flex flex-col gap-5">
                <FormField label="Action" htmlFor="eco-action">
                  <select
                    id="eco-action"
                    value={action}
                    onChange={(e) => setAction(e.target.value as typeof action)}
                    className="field"
                  >
                    <option value="give">Give</option>
                    <option value="take">Take</option>
                    <option value="set">Set balance to</option>
                  </select>
                </FormField>

                <FormField label="Amount" htmlFor="eco-amount">
                  <input
                    id="eco-amount"
                    type="number"
                    min="0"
                    value={amount}
                    onChange={(e) => setAmount(e.target.value)}
                    className="field mono"
                  />
                </FormField>

                <SubmitButton pending={submitting} pendingLabel="Applying" block>
                  Apply
                </SubmitButton>
              </form>

              {lookupResult?.success && lookupResult.username && (
                <Link to={`/lookup?player=${encodeURIComponent(lookupResult.username)}`} className="link self-center text-[13px]">
                  Full profile <span aria-hidden="true">→</span>
                </Link>
              )}
            </div>
          </Instrument>

          <div className="flex min-w-0 flex-col gap-12 lg:col-start-1 lg:row-start-1">
            <Panel title="Balance distribution" meta={`${distribution.length} BUCKETS`}>
              {distribution.length === 0 ? (
                <EmptyState code="NO DATA" title="No balances tracked yet." />
              ) : (
                <ul className="flex flex-col gap-2">
                  {distribution.map((bucket) => (
                    <li key={bucket.label} className="flex items-center gap-3">
                      <span className="readout w-20 shrink-0 text-ink-2">{bucket.label}</span>
                      <div className="h-3 flex-1 border border-rule bg-bg-deep" aria-hidden="true">
                        <div className="h-full bg-accent" style={{ width: `${(bucket.count / maxBucket) * 100}%` }} />
                      </div>
                      <span className="readout w-10 shrink-0 text-right">{bucket.count}</span>
                    </li>
                  ))}
                </ul>
              )}
            </Panel>

            <Panel title="Balance leaderboard" meta={`TOP ${topPlayers.length}`} flush>
              {topPlayers.length === 0 ? (
                <EmptyState code="NO DATA" title="No balances tracked yet." />
              ) : (
                <Rows as="ol">
                  {topPlayers.map((entry, i) => (
                    <Row key={entry.uuid} className="grid-cols-[2.5rem_auto_minmax(0,1fr)_auto_auto] items-center gap-3">
                      <span className="readout text-ink-2">#{String(i + 1).padStart(2, '0')}</span>
                      <PlayerHead uuid={entry.uuid} name={entry.username} size={20} />
                      <Link to={`/lookup?player=${encodeURIComponent(entry.username)}`} className="row-link callsign truncate">
                        {entry.username}
                      </Link>
                      <span className="readout text-ok">
                        {stats.currencySymbol}
                        {entry.balance.toLocaleString()}
                      </span>
                      <RowArrow />
                    </Row>
                  ))}
                </Rows>
              )}
            </Panel>
          </div>
        </div>
      </div>
    </DashboardLayout>
  );
}
