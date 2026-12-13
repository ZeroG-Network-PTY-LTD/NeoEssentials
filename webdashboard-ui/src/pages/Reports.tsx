import { useEffect, useState } from 'react';
import DashboardLayout from '../layouts/DashboardLayout';
import PageHeading from '../components/Dashboard/PageHeading';
import { Acquiring, Button, Callsign, EmptyState, Panel, Phase, Row, Rows, SwitchBank } from '../components/ui';
import { useToast } from '../lib/toast';
import * as mcApi from '../lib/mcApi';
import type { ReportEntry, ReportStatus } from '../types';

type ReportFilter = 'pending' | 'all';

export default function Reports() {
  const { showToast } = useToast();
  const [reports, setReports] = useState<ReportEntry[]>([]);
  const [loading, setLoading] = useState(true);
  const [showAll, setShowAll] = useState(false);
  const [busyId, setBusyId] = useState<string | null>(null);

  const refresh = (all = showAll) => {
    setLoading(true);
    (all ? mcApi.allReports() : mcApi.pendingReports())
      .then(setReports)
      .finally(() => setLoading(false));
  };

  useEffect(() => refresh(showAll), [showAll]);

  const review = async (id: string, status: ReportStatus) => {
    setBusyId(id);
    try {
      await mcApi.reviewReport(id, status);
      showToast(status === 'DISMISSED' ? 'Report dismissed.' : 'Report marked reviewed.');
      refresh();
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Review failed.', true);
    } finally {
      setBusyId(null);
    }
  };

  const pendingCount = reports.filter((r) => r.status === 'PENDING').length;

  if (loading) {
    return (
      <DashboardLayout>
        <PageHeading title="Reports" />
        <Acquiring lines={3} className="max-w-[720px]" />
      </DashboardLayout>
    );
  }

  return (
    <DashboardLayout>
      <PageHeading
        title="Reports"
        count={reports.length}
        subtitle="Player-filed reports from the in-game /report command."
        action={
          <SwitchBank<ReportFilter>
            label="Report status"
            value={showAll ? 'all' : 'pending'}
            onChange={(v) => setShowAll(v === 'all')}
            options={[
              { value: 'pending', label: `Pending${pendingCount > 0 ? ` (${pendingCount})` : ''}` },
              { value: 'all', label: 'All' },
            ]}
          />
        }
      />

      <Panel title="Reports" meta={`${reports.length} REPORT${reports.length === 1 ? '' : 'S'}`} flush>
        {reports.length === 0 ? (
          <EmptyState code="NO REPORTS" title={showAll ? 'No reports on file.' : 'No pending reports.'} />
        ) : (
          <Rows>
            {reports.map((r) => (
              <Row
                key={r.id}
                status={r.status.toLowerCase()}
                className="grid-cols-1 items-start gap-3 md:grid-cols-[auto_minmax(0,1fr)_auto]"
              >
                <Phase status={r.status} />
                <div className="min-w-0">
                  <div>
                    <Callsign>{r.reporterName}</Callsign>
                    <span className="text-ink-2"> reported </span>
                    <Callsign>{r.targetName}</Callsign>
                  </div>
                  <p className="mt-1 break-words text-[14px] text-ink-2">{r.reason}</p>
                  <p className="readout mt-1 text-ink-2">
                    {new Date(r.timestamp).toLocaleString()}
                    {r.status !== 'PENDING' && r.reviewedBy && (
                      <> · {r.status === 'DISMISSED' ? 'Dismissed' : 'Reviewed'} by {r.reviewedBy} · {new Date(r.reviewedAt).toLocaleString()}</>
                    )}
                  </p>
                </div>
                {r.status === 'PENDING' && (
                  <div className="flex shrink-0 gap-2">
                    <Button variant="ok" size="sm" onClick={() => review(r.id, 'REVIEWED')} disabled={busyId === r.id}>
                      Reviewed
                    </Button>
                    <Button variant="secondary" size="sm" onClick={() => review(r.id, 'DISMISSED')} disabled={busyId === r.id}>
                      Dismiss
                    </Button>
                  </div>
                )}
              </Row>
            ))}
          </Rows>
        )}
      </Panel>
    </DashboardLayout>
  );
}
