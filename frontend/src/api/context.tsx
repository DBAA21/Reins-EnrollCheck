import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from "react";
import type { ApiClient } from "./client";

const ApiContext = createContext<ApiClient | null>(null);

export function ApiProvider({ client, children }: { client: ApiClient; children: ReactNode }) {
  return <ApiContext.Provider value={client}>{children}</ApiContext.Provider>;
}

export function useApi(): ApiClient {
  const api = useContext(ApiContext);
  if (!api) throw new Error("useApi outside ApiProvider");
  return api;
}

export type Load<T> =
  | { state: "loading" }
  | { state: "error"; error: unknown }
  | { state: "ready"; data: T };

/** Loads data with the API client; `reload` runs it again (for "Try again"). */
export function useLoad<T>(fn: (api: ApiClient) => Promise<T>, deps: unknown[]): Load<T> & { reload: () => void } {
  const api = useApi();
  const [load, setLoad] = useState<Load<T>>({ state: "loading" });
  const [tick, setTick] = useState(0);
  const reload = useCallback(() => setTick((t) => t + 1), []);
  useEffect(() => {
    let live = true;
    setLoad({ state: "loading" });
    fn(api).then(
      (data) => live && setLoad({ state: "ready", data }),
      (error) => live && setLoad({ state: "error", error }),
    );
    return () => {
      live = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [api, tick, ...deps]);
  return { ...load, reload };
}
