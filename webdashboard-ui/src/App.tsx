import { Navigate, Route, Routes, useLocation } from 'react-router-dom';
import { AuthProvider, useAuth } from './lib/auth';
import { ToastProvider } from './lib/toast';
import DashboardLayout from './layouts/DashboardLayout';
import { GalaxyBackground } from './components/ui/chrome';
import { ChartBand } from './components/ui/panels';
import { Notice } from './components/ui/status';
import Login from './pages/Login';
import LoginLink from './pages/LoginLink';
import Overview from './pages/Overview';
import Players from './pages/Players';
import Economy from './pages/Economy';
import Warps from './pages/Warps';
import Kits from './pages/Kits';
import Holograms from './pages/Holograms';
import Discord from './pages/Discord';
import Users from './pages/Users';
import Reports from './pages/Reports';
import ReportPlayer from './pages/ReportPlayer';
import IpBans from './pages/IpBans';
import Jails from './pages/Jails';
import Backups from './pages/Backups';
import Commands from './pages/Commands';
import Logs from './pages/Logs';
import Permissions from './pages/Permissions';
import Settings from './pages/Settings';
import PublicLookup from './pages/PublicLookup';

function RequireAuth({ children }: { children: React.ReactNode }) {
  const { token, loading } = useAuth();
  const location = useLocation();

  if (loading) return null;
  if (!token) return <Navigate to="/login" replace state={{ from: location.pathname }} />;
  return <>{children}</>;
}

/**
 * Route-level permission guard for pages that are admin-only (or gated behind a specific
 * CUSTOM-role tab grant) on the backend: mirrors the same isAdmin/can() checks DashboardLayout
 * already uses to hide these nav links, so direct URL navigation can't bypass them. Must be
 * nested inside <RequireAuth> (assumes a logged-in user already exists).
 */
function RequirePermission({ tab, children }: { tab: string; children: React.ReactNode }) {
  const { isAdmin, can } = useAuth();

  if (!isAdmin && !can(tab)) {
    return (
      <DashboardLayout>
        <ChartBand kicker={`RESTRICTED · ${tab.toUpperCase()}`} title="Access required" />
        <Notice tone="hold" code="DENIED" className="max-w-[640px]">
          You don't have permission to view this page.
        </Notice>
      </DashboardLayout>
    );
  }
  return <>{children}</>;
}

export default function App() {
  return (
    <AuthProvider>
      <ToastProvider>
        {/* Static star chart behind every route (fixed, z -1, aria-hidden). */}
        <GalaxyBackground />
        <Routes>
          <Route path="/login" element={<Login />} />
          {/* The one-time link from /dashboard in game. */}
          <Route path="/login/link" element={<LoginLink />} />
          <Route
            path="/"
            element={
              <RequireAuth>
                <Overview />
              </RequireAuth>
            }
          />
          <Route
            path="/players"
            element={
              <RequireAuth>
                <Players />
              </RequireAuth>
            }
          />
          <Route
            path="/economy"
            element={
              <RequireAuth>
                <Economy />
              </RequireAuth>
            }
          />
          <Route
            path="/warps"
            element={
              <RequireAuth>
                <Warps />
              </RequireAuth>
            }
          />
          <Route
            path="/kits"
            element={
              <RequireAuth>
                <Kits />
              </RequireAuth>
            }
          />
          <Route
            path="/holograms"
            element={
              <RequireAuth>
                <Holograms />
              </RequireAuth>
            }
          />
          <Route
            path="/discord"
            element={
              <RequireAuth>
                <Discord />
              </RequireAuth>
            }
          />
          <Route
            path="/users"
            element={
              <RequireAuth>
                <RequirePermission tab="users">
                  <Users />
                </RequirePermission>
              </RequireAuth>
            }
          />
          <Route
            path="/reports"
            element={
              <RequireAuth>
                <RequirePermission tab="moderation">
                  <Reports />
                </RequirePermission>
              </RequireAuth>
            }
          />
          <Route
            path="/report"
            element={
              <RequireAuth>
                <ReportPlayer />
              </RequireAuth>
            }
          />
          <Route
            path="/ip-bans"
            element={
              <RequireAuth>
                <RequirePermission tab="moderation">
                  <IpBans />
                </RequirePermission>
              </RequireAuth>
            }
          />
          <Route
            path="/jails"
            element={
              <RequireAuth>
                <RequirePermission tab="moderation">
                  <Jails />
                </RequirePermission>
              </RequireAuth>
            }
          />
          <Route
            path="/backups"
            element={
              <RequireAuth>
                <Backups />
              </RequireAuth>
            }
          />
          <Route
            path="/commands"
            element={
              <RequireAuth>
                <Commands />
              </RequireAuth>
            }
          />
          <Route
            path="/logs"
            element={
              <RequireAuth>
                <Logs />
              </RequireAuth>
            }
          />
          <Route
            path="/permissions"
            element={
              <RequireAuth>
                <RequirePermission tab="permissions">
                  <Permissions />
                </RequirePermission>
              </RequireAuth>
            }
          />
          <Route
            path="/settings"
            element={
              <RequireAuth>
                <Settings />
              </RequireAuth>
            }
          />
          {/* No auth guard: mirrors the mod's own PUBLIC /api/public/moderation/* routes. */}
          <Route path="/lookup" element={<PublicLookup />} />
          <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>
      </ToastProvider>
    </AuthProvider>
  );
}
