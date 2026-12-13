import { useState, type FormEvent } from 'react';
import DashboardLayout from '../layouts/DashboardLayout';
import PageHeading from '../components/Dashboard/PageHeading';
import { Instrument, SubmitButton } from '../components/ui';
import { useToast } from '../lib/toast';
import * as mcApi from '../lib/mcApi';

/** Ported from the external dashboard's Pages/Dashboard/Commands.tsx: useForm() became plain
 * useState; recentlySuccessful became a local timed flag set from the mcApi call's own result. */

const QUICK_COMMANDS = ['time set day', 'time set night', 'weather clear', 'weather rain'];

export default function Commands() {
  const { showToast } = useToast();
  const [command, setCommand] = useState('');
  const [submitting, setSubmitting] = useState(false);

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!command.trim()) return;
    setSubmitting(true);
    try {
      await mcApi.runCommand(command.trim());
      showToast('Command sent.');
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Command failed.', true);
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <DashboardLayout>
      <PageHeading title="Commands" subtitle="Run a command directly on the server console." />

      <Instrument label="CONSOLE" className="max-w-[880px]">
        <form onSubmit={submit} className="flex flex-col gap-5">
          <div>
            <label htmlFor="console-command" className="field-label">
              Command
            </label>
            <div className="mt-2 flex items-center gap-2">
              <span className="readout text-ink-2" aria-hidden="true">
                /
              </span>
              <input
                id="console-command"
                value={command}
                onChange={(e) => setCommand(e.target.value)}
                placeholder="broadcast Hello everyone!"
                className="field field--log min-w-0 flex-1"
                autoComplete="off"
                spellCheck={false}
              />
              <SubmitButton pending={submitting} pendingLabel="Running">
                Run
              </SubmitButton>
            </div>
          </div>
          <div>
            <p className="code-micro text-ink-2">Quick commands</p>
            <div className="mt-2 flex flex-wrap gap-2">
              {QUICK_COMMANDS.map((cmd) => (
                <button key={cmd} type="button" onClick={() => setCommand(cmd)} className="btn btn-secondary btn-sm mono">
                  /{cmd}
                </button>
              ))}
            </div>
          </div>
        </form>
      </Instrument>
    </DashboardLayout>
  );
}
