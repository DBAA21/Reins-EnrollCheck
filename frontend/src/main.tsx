import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { createBrowserRouter, Navigate, RouterProvider } from "react-router";
import type { ApiClient } from "@/api/client";
import { ApiProvider } from "@/api/context";
import { HttpApiClient } from "@/api/http-client";
import { AuthProvider, ORG_ROLES, useRole } from "@/components/Auth";
import { RequireRole } from "@/components/RequireRole";
import { AppShell } from "@/components/AppShell";
import { ToastProvider } from "@/components/Toast";
import { TooltipProvider } from "@/components/ui/tooltip";
import { MockApiClient } from "@/mocks/mock-client";
import { ApprovalsPage } from "@/pages/ApprovalsPage";
import { AuditLogPage } from "@/pages/AuditLogPage";
import { DesignPage } from "@/pages/DesignPage";
import { NewPacketPage } from "@/pages/NewPacketPage";
import { NotFoundPage } from "@/pages/NotFoundPage";
import { OrganizationPage } from "@/pages/OrganizationPage";
import { OrganizationsPage } from "@/pages/OrganizationsPage";
import { OutboxPage } from "@/pages/OutboxPage";
import { AdminLayout } from "@/pages/admin/AdminLayout";
import { ChecklistsPage } from "@/pages/admin/ChecklistsPage";
import { KnowledgePage } from "@/pages/admin/KnowledgePage";
import { ModelConnectionPage } from "@/pages/admin/ModelConnectionPage";
import { RequirementsPage } from "@/pages/admin/RequirementsPage";
import { SettingsPage } from "@/pages/admin/SettingsPage";
import { DocumentViewerPage } from "@/pages/DocumentViewerPage";
import { UsersPage } from "@/pages/admin/UsersPage";
import { PacketReviewPage } from "@/pages/PacketReviewPage";
import { PacketsPage } from "@/pages/PacketsPage";
import "@/styles/index.css";

// `npm run dev:api` (Vite mode "api") talks to enrollcheck-web through the dev proxy; every other mode, the a11y
// tests included, runs on synthetic mock data (D13).
const api: ApiClient = import.meta.env.MODE === "api" ? new HttpApiClient() : new MockApiClient();

/** DESIGN.md pattern k: Packets for Staff and Org admins, Organizations for a platform admin. */
function Home() {
  return useRole() === "PLATFORM_ADMIN" ? <OrganizationsPage /> : <PacketsPage />;
}

const router = createBrowserRouter([
  {
    element: <AppShell />,
    children: [
      { path: "/", element: <Home /> },
      { path: "/new", element: <RequireRole roles={ORG_ROLES}><NewPacketPage /></RequireRole> },
      { path: "/packets/:packetId", element: <RequireRole roles={ORG_ROLES}><PacketReviewPage /></RequireRole> },
      { path: "/packets/:packetId/audit", element: <RequireRole roles={ORG_ROLES}><AuditLogPage /></RequireRole> },
      { path: "/packets/:packetId/documents/:documentId", element: <RequireRole roles={ORG_ROLES}><DocumentViewerPage /></RequireRole> },
      { path: "/approvals", element: <RequireRole roles={ORG_ROLES}><ApprovalsPage /></RequireRole> },
      { path: "/outbox", element: <RequireRole roles={ORG_ROLES}><OutboxPage /></RequireRole> },
      { path: "/organizations/:orgId", element: <RequireRole roles={["PLATFORM_ADMIN"]}><OrganizationPage /></RequireRole> },
      {
        path: "/admin",
        element: <RequireRole roles={["ORG_ADMIN"]}><AdminLayout /></RequireRole>,
        children: [
          { index: true, element: <Navigate to="/admin/users" replace /> },
          { path: "users", element: <UsersPage /> },
          { path: "checklists", element: <ChecklistsPage /> },
          { path: "knowledge", element: <KnowledgePage /> },
          { path: "requirements", element: <RequirementsPage /> },
          { path: "settings", element: <SettingsPage /> },
          { path: "model-connection", element: <ModelConnectionPage /> },
        ],
      },
      { path: "/design", element: <DesignPage /> },
      { path: "*", element: <NotFoundPage /> },
    ],
  },
]);

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <ApiProvider client={api}>
      <TooltipProvider delayDuration={300}>
        <ToastProvider>
          <AuthProvider>
            <RouterProvider router={router} />
          </AuthProvider>
        </ToastProvider>
      </TooltipProvider>
    </ApiProvider>
  </StrictMode>,
);
