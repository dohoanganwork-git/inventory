import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { api, getToken, setToken, setUnauthorizedHandler, setViewBranch } from '../api/client';
import type { Branch, Role, User } from '../api/types';

const VIEW_BRANCH_KEY = 'kho_view_branch';
function loadViewBranch(): string | null {
  try { return localStorage.getItem(VIEW_BRANCH_KEY) || null; } catch { return null; }
}

interface AuthState {
  user: User | null;
  loading: boolean;
  login: (username: string, password: string) => Promise<User>;
  logout: () => void;
  refresh: () => Promise<void>;
  setUser: (u: User) => void;
  hasRole: (...roles: Role[]) => boolean;
  canSeeValues: boolean;
  /** Danh sách cơ sở. */
  branches: Branch[];
  /** Cơ sở đang xem: cơ sở của tài khoản (Quản lý, Nhân viên) hoặc cơ sở Kế toán chọn; null = tất cả cơ sở. */
  scopeBranchId: string | null;
  scopeLabel: string;
  /** Chỉ Kế toán (không gắn cơ sở) được chọn cơ sở để xem. */
  canPickBranch: boolean;
  setViewBranchId: (id: string | null) => void;
}

const Ctx = createContext<AuthState | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<User | null>(null);
  const [loading, setLoading] = useState(true);
  const [branches, setBranches] = useState<Branch[]>([]);
  const [viewBranchId, setViewBranchIdState] = useState<string | null>(loadViewBranch);

  const logout = useCallback(() => {
    api.post('/auth/logout').catch(() => undefined);
    setToken(null);
    setUser(null);
  }, []);

  const refresh = useCallback(async () => {
    if (!getToken()) { setLoading(false); return; }
    try {
      const { data } = await api.get<User>('/auth/me');
      setUser(data);
    } catch {
      setToken(null);
      setUser(null);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    setUnauthorizedHandler(() => setUser(null));
    refresh();
  }, [refresh]);

  useEffect(() => {
    if (!user) return;
    api.get<Branch[]>('/branches', { params: { branchId: undefined } }).then((r) => setBranches(r.data)).catch(() => undefined);
  }, [user]);

  // Chỉ Kế toán dùng cơ sở chọn xem; tài khoản thuộc cơ sở luôn dùng cơ sở của mình.
  const canPickBranch = !!user && !user.branch;
  const effectiveView = canPickBranch && branches.some((b) => b.id === viewBranchId) ? viewBranchId : null;
  setViewBranch(effectiveView);

  const setViewBranchId = useCallback((id: string | null) => {
    setViewBranchIdState(id);
    setViewBranch(id);
    try { if (id) localStorage.setItem(VIEW_BRANCH_KEY, id); else localStorage.removeItem(VIEW_BRANCH_KEY); } catch { /* bỏ qua */ }
  }, []);

  const login = useCallback(async (username: string, password: string) => {
    const { data } = await api.post<{ token: string; user: User }>('/auth/login', { username, password });
    setToken(data.token);
    setUser(data.user);
    return data.user;
  }, []);

  const scopeBranchId = user?.branch ? user.branch.id : effectiveView;
  const scopeLabel = user?.branch ? user.branch.name
    : effectiveView ? (branches.find((b) => b.id === effectiveView)?.name ?? '') : 'Tất cả cơ sở';

  const value = useMemo<AuthState>(() => ({
    user, loading, login, logout, refresh, setUser,
    hasRole: (...roles) => !!user && roles.includes(user.role),
    canSeeValues: !!user && user.role !== 'STAFF',
    branches, scopeBranchId, scopeLabel, canPickBranch, setViewBranchId,
  }), [user, loading, login, logout, refresh, branches, scopeBranchId, scopeLabel, canPickBranch, setViewBranchId]);

  return <Ctx.Provider value={value}>{children}</Ctx.Provider>;
}

export function useAuth() {
  const c = useContext(Ctx);
  if (!c) throw new Error('useAuth phải dùng trong AuthProvider');
  return c;
}
