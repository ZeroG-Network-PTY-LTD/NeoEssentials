import { useState, type FormEvent } from 'react';
import DashboardLayout from '../layouts/DashboardLayout';
import PageHeading from '../components/Dashboard/PageHeading';
import { FormField, Instrument, SubmitButton } from '../components/ui';
import { useToast } from '../lib/toast';
import * as mcApi from '../lib/mcApi';

export default function ReportPlayer() {
  const { showToast } = useToast();
  const [targetName, setTargetName] = useState('');
  const [reason, setReason] = useState('');
  const [submitting, setSubmitting] = useState(false);

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!targetName.trim() || !reason.trim()) return;
    setSubmitting(true);
    try {
      await mcApi.fileReport(targetName.trim(), reason.trim());
      showToast(`Report filed against '${targetName.trim()}'. Staff will review it soon.`);
      setTargetName('');
      setReason('');
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Failed to file report.', true);
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <DashboardLayout>
      <PageHeading
        title="Report a player"
        subtitle="Let staff know about rule-breaking or bad behavior. Same as using /report in-game."
      />

      <div className="max-w-[480px]">
        <Instrument label="FILE REPORT" title="File a report">
          <form onSubmit={submit} className="flex flex-col gap-5">
            <FormField label="Player" htmlFor="report-target">
              <input
                id="report-target"
                value={targetName}
                onChange={(e) => setTargetName(e.target.value)}
                placeholder="Username"
                autoComplete="off"
                className="field font-mono"
              />
            </FormField>

            <FormField label="Reason" htmlFor="report-reason">
              <textarea
                id="report-reason"
                value={reason}
                onChange={(e) => setReason(e.target.value)}
                rows={4}
                placeholder="What happened?"
                className="field resize-none"
              />
            </FormField>

            <div>
              <SubmitButton pending={submitting} pendingLabel="Filing">
                File report
              </SubmitButton>
            </div>
          </form>
        </Instrument>
      </div>
    </DashboardLayout>
  );
}
