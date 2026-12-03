import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { createBrowserRouter, RouterProvider } from "react-router";
import type { ApiClient } from "@/api/client";
import { ApiProvider } from "@/api/context";
import { HttpApiClient } from "@/api/http-client";
import { AuthProvider } from "@/components/Auth";
import { AppShell } from "@/components/AppShell";
import { ToastProvider } from "@/components/Toast";
import { TooltipProvider } from "@/components/ui/tooltip";
import { MockApiClient } from "@/mocks/mock-client";
import { ApprovalsPage } from "@/pages/ApprovalsPage";
import { AuditLogPage } from "@/pages/AuditLogPage";
import { DesignPage } from "@/pages/DesignPage";
import { NewPacketPage } from "@/pages/NewPacketPage";
import { NotFoundPage } from "@/pages/NotFoundPage";
import { PacketReviewPage } from "@/pages/PacketReviewPage";
import { PacketsPage } from "@/pages/PacketsPage";
import "@/styles/index.css";

// `npm run dev:api` (Vite mode "api") talks to enrollcheck-web through the dev proxy; every other mode, the a11y
// tests included, runs on synthetic mock data (D13).
const api: ApiClient = import.meta.env.MODE === "api" ? new HttpApiClient() : new MockApiClient();

const router = createBrowserRouter([
  {
    element: <AppShell />,
    children: [
      { path: "/", element: <PacketsPage /> },
      { path: "/new", element: <NewPacketPage /> },
      { path: "/packets/:packetId", element: <PacketReviewPage /> },
      { path: "/packets/:packetId/audit", element: <AuditLogPage /> },
      { path: "/approvals", element: <ApprovalsPage /> },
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
