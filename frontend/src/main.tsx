import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { createBrowserRouter, RouterProvider } from "react-router";
import { ApiProvider } from "@/api/context";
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

// Until enrollcheck-web serves the REST API, the app runs on synthetic mock data (D13).
const api = new MockApiClient();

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
          <RouterProvider router={router} />
        </ToastProvider>
      </TooltipProvider>
    </ApiProvider>
  </StrictMode>,
);
