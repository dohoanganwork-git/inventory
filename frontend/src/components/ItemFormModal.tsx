import { Col, Form, Input, InputNumber, Modal, Row, Select } from 'antd';
import { useEffect, useState } from 'react';
import type { Category, Item, Supplier } from '../api/types';
import { api, showError } from '../api/client';
import { ui } from '../utils/globals';
import { useAuth } from '../auth/AuthContext';

interface Props { open: boolean; item?: Item | null; categories: Category[]; suppliers: Supplier[]; onClose: () => void; onSaved: () => void }

export default function ItemFormModal({ open, item, categories, suppliers, onClose, onSaved }: Props) {
  const [form] = Form.useForm();
  const [saving, setSaving] = useState(false);
  const { user, branches } = useAuth();
  const activeBranches = branches.filter((b) => b.active);
  const ownBranch = user?.branch?.name;

  useEffect(() => {
    if (!open) return;
    form.resetFields();
    if (item) {
      form.setFieldsValue({ ...item, categoryId: item.category?.id, supplierId: item.supplier?.id });
    } else {
      // Mặt hàng dùng chung; mỗi cơ sở có mốc cảnh báo riêng
      form.setFieldsValue({ unit: 'Chai', thresholds: activeBranches.map((b) => ({ branchId: b.id, minStock: 10, maxStock: null })) });
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open, item, form]);

  const save = async () => {
    const v = await form.validateFields().catch(() => null);
    if (!v) return;
    setSaving(true);
    try {
      if (item) await api.put(`/items/${item.id}`, v);
      else await api.post('/items', v);
      ui.message.success(item ? 'Cập nhật mặt hàng thành công' : 'Thêm mặt hàng thành công');
      onSaved();
    } catch (e) { showError(e); } finally { setSaving(false); }
  };

  return (
    <Modal open={open} title={item ? `Chỉnh sửa: ${item.name}` : 'Thêm mặt hàng mới'} onOk={save} onCancel={onClose}
      okText="Lưu" cancelText="Hủy" confirmLoading={saving} width={680} destroyOnHidden>
      <Form form={form} layout="vertical">
        <Form.Item name="name" label="Tên mặt hàng" rules={[{ required: true, message: 'Vui lòng nhập tên mặt hàng' }]}>
          <Input placeholder="vd: Bia Tê Tê Craft Beer Pale Ale 330ml" />
        </Form.Item>
        <Row gutter={12}>
          <Col xs={24} sm={12}>
            <Form.Item name="code" label="Mã hàng" rules={[{ required: true, message: 'Vui lòng nhập mã hàng' }]}>
              <Input placeholder="vd: TT-PALE" style={{ textTransform: 'uppercase' }} />
            </Form.Item>
          </Col>
          <Col xs={24} sm={12}>
            <Form.Item name="posCode" label="Mã trên POS (Sapo)" tooltip="Dùng để khớp file doanh số POS cuối ngày" rules={[{ required: true, message: 'Vui lòng nhập mã POS' }]}>
              <Input placeholder="vd: SKU1001" />
            </Form.Item>
          </Col>
          <Col xs={24} sm={12}>
            <Form.Item name="categoryId" label="Loại hàng" rules={[{ required: true, message: 'Vui lòng chọn loại hàng' }]}
              extra={categories.length === 0 ? 'Chưa có loại hàng – hãy thêm loại hàng trước' : undefined}>
              <Select showSearch optionFilterProp="label" placeholder="Chọn loại hàng"
                options={categories.filter((c) => c.active || c.id === item?.category?.id).map((c) => ({ value: c.id, label: c.name }))} />
            </Form.Item>
          </Col>
          <Col xs={24} sm={12}>
            <Form.Item name="supplierId" label="Nhà cung cấp chính">
              <Select allowClear showSearch optionFilterProp="label" placeholder="Chọn nhà cung cấp"
                options={suppliers.filter((s) => s.active || s.id === item?.supplier?.id).map((s) => ({ value: s.id, label: s.name }))} />
            </Form.Item>
          </Col>
          <Col xs={12} sm={6}>
            <Form.Item name="unit" label="Đơn vị tính" rules={[{ required: true, message: 'Nhập ĐVT' }]}>
              <Select options={['Chai', 'Lon', 'Thùng', 'Đĩa', 'Cái', 'Hộp', 'Túi'].map((u) => ({ value: u, label: u }))} showSearch />
            </Form.Item>
          </Col>
          {item && (
            <>
              <Col xs={12} sm={6}>
                <Form.Item name="minStock" label={`Mốc tồn thấp${ownBranch ? ` (${ownBranch})` : ''}`}
                  tooltip="Mốc riêng của cơ sở bạn – hệ thống cảnh báo khi tồn kho ≤ mốc này" rules={[{ required: true, message: 'Nhập mốc' }]}>
                  <InputNumber min={0} style={{ width: '100%' }} />
                </Form.Item>
              </Col>
              <Col xs={12} sm={6}>
                <Form.Item name="maxStock" label="Mức tồn tối đa" tooltip="Không bắt buộc – cảnh báo khi tồn vượt mức">
                  <InputNumber min={0} style={{ width: '100%' }} />
                </Form.Item>
              </Col>
            </>
          )}
          <Col xs={12} sm={6}>
            <Form.Item name="salePrice" label="Giá bán (đ)">
              <InputNumber min={0} step={1000} style={{ width: '100%' }} formatter={(v) => `${v ?? ''}`.replace(/\B(?=(\d{3})+(?!\d))/g, '.')}
                parser={(v) => Number((v ?? '').replace(/\./g, '')) as unknown as 0} />
            </Form.Item>
          </Col>
        </Row>
        {!item && activeBranches.length > 0 && (
          <div className="threshold-box">
            <div className="threshold-title">Mốc cảnh báo tồn kho theo từng cơ sở</div>
            <Form.List name="thresholds">
              {(fields) => fields.map((f, idx) => (
                <Row gutter={12} key={f.key} align="middle">
                  <Form.Item name={[f.name, 'branchId']} hidden><Input /></Form.Item>
                  <Col xs={24} sm={8}><div className="threshold-branch">{activeBranches[idx]?.name}</div></Col>
                  <Col xs={12} sm={8}>
                    <Form.Item name={[f.name, 'minStock']} label="Mốc tồn thấp" rules={[{ required: true, message: 'Nhập mốc' }]}>
                      <InputNumber min={0} style={{ width: '100%' }} />
                    </Form.Item>
                  </Col>
                  <Col xs={12} sm={8}>
                    <Form.Item name={[f.name, 'maxStock']} label="Mức tồn tối đa">
                      <InputNumber min={0} style={{ width: '100%' }} placeholder="Không bắt buộc" />
                    </Form.Item>
                  </Col>
                </Row>
              ))}
            </Form.List>
          </div>
        )}
      </Form>
    </Modal>
  );
}
