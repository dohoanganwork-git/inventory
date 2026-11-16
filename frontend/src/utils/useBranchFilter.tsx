import { Select } from 'antd';
import { EnvironmentOutlined } from '@ant-design/icons';
import { useAuth } from '../auth/AuthContext';

/**
 * Bộ lọc cơ sở cho các màn hình gộp dữ liệu hai cơ sở (chỉ Kế toán – không gắn cơ sở).
 * Đồng bộ với ô chọn cơ sở ở thanh trên. Quản lý, Nhân viên luôn xem cơ sở của mình nên không hiện bộ lọc.
 */
export function useBranchFilter() {
  const { canPickBranch, branches, scopeBranchId, scopeLabel, setViewBranchId } = useAuth();
  const value = scopeBranchId ?? '';
  return {
    /** Cơ sở đang xem; null = cả hai cơ sở. */
    branchId: scopeBranchId,
    /** Đang xem gộp cả hai cơ sở (hiện cột "Cơ sở"). */
    isAll: !scopeBranchId,
    label: scopeLabel,
    /** Tham số gửi kèm yêu cầu GET ('' = cả hai cơ sở). */
    param: canPickBranch ? value : undefined,
    filter: canPickBranch ? (
      <Select value={value} onChange={(v) => setViewBranchId(v || null)} style={{ minWidth: 160 }}
        suffixIcon={<EnvironmentOutlined />} aria-label="Lọc theo cơ sở" popupMatchSelectWidth={false}
        options={[{ value: '', label: 'Cả hai cơ sở' }, ...branches.map((b) => ({ value: b.id, label: b.name }))]} />
    ) : null,
  };
}
