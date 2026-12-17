import React, { useCallback, useEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { Plus, RefreshCw, Download, ArrowRight, Building2, Sparkles, ExternalLink, History, ArrowLeft, Eye, X, Upload, FileText, Paperclip, Trash2, Mail, Phone, CheckCircle2 } from 'lucide-react';
import api from '../../services/api';
import { useAuth } from '../../context/AuthContext';
import useRealtimeSync from '../../hooks/useRealtimeSync';
import { DataTable, Dialog, Field, Select, Status, buttonClass, primaryClass, inputClass } from './SalesComponents';
import { SalesFormFields } from './SalesForms';
import { ContractDetail, getSignedDateBounds, validateSignedDate } from './SalesContracts';
import { SalesPolicyPanel, QuoteRoutingDetail } from './SalesPricingPanels';
import { SalesSprintAndCrTab } from './SalesDeliveryAndCrPanels';
import { SalesOrganizationTab, SalesTasksTab, SalesHrTab } from './SalesOrgAndHrPanels';
import PreSalesCapacityCard, { pickDefaultPreSalesEngineerIds } from '../tech/components/PreSalesCapacityCard';
import ProvisionProjectFromHandoverModal from '../tech/components/ProvisionProjectFromHandoverModal';
import TechSalesHubView from '../tech/components/TechSalesHubView';
import { labels, money, dateText, approvalLabels } from './salesUtils';

const emptyData = { customers: [], opportunities: [], activities: [], products: [], quotations: [], contracts: [], handovers: [] };
const tabLabels = { overview: 'Tổng quan', customers: 'Khách hàng', opportunities: 'Cơ hội', activities: 'Chăm sóc', tasks: 'Giao việc', products: 'Sản phẩm & dịch vụ', quotations: 'Báo giá', contracts: 'Hợp đồng', handovers: 'Bàn giao', delivery: 'Nghiệm thu Sprint & CR', organization: 'Đội ngũ & Phân quyền', hr: 'Nhân sự & Tuyển dụng', policy: 'Chính sách giá', technical: 'Thẩm định Công nghệ', technicalHistory: 'Lịch sử thẩm định' };
const formTitles = { customer: 'Khách hàng', contact: 'Người liên hệ', opportunity: 'Cơ hội bán hàng', activity: 'Lịch chăm sóc', product: 'Sản phẩm / dịch vụ', quotation: 'Lập phiên bản báo giá', contract: 'Nháp hợp đồng', handover: 'Bàn giao hợp đồng' };

export default function SalesPage() {
  const { userId, role } = useAuth();
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const [context, setContext] = useState(null);
  const [data, setData] = useState(emptyData);
  const [orgData, setOrgData] = useState({ summary: {}, teams: [], members: [], titleDefinitions: [] });
  const [tasksData, setTasksData] = useState([]);
  const [hrData, setHrData] = useState({ summary: {}, staffingRequests: [], requisitions: [] });
  const [deliveryOverview, setDeliveryOverview] = useState({});
  const [readyHandoversMap, setReadyHandoversMap] = useState({});
  const [provisionHandover, setProvisionHandover] = useState(null);
  const [techReviewDetail, setTechReviewDetail] = useState(null);
  const [preSalesCapacity, setPreSalesCapacity] = useState(null);
  const [selectedPreSalesEngIds, setSelectedPreSalesEngIds] = useState([]);

  const handlePreSalesCapacityLoaded = useCallback((cap) => {
    setPreSalesCapacity(cap || null);
    setSelectedPreSalesEngIds(pickDefaultPreSalesEngineerIds(cap?.availableEngineers || []));
  }, []);

  const togglePreSalesEngineer = useCallback((uid) => {
    setSelectedPreSalesEngIds((prev) =>
      prev.includes(uid) ? prev.filter((id) => id !== uid) : [...prev, uid]
    );
  }, []);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [busy, setBusy] = useState(false);
  const mutationLock = useRef(false);
  const [modal, setModal] = useState(null);
  const [form, setForm] = useState({});
  const [formError, setFormError] = useState('');
  const [customerDetail, setCustomerDetail] = useState(null);
  const [quoteDetail, setQuoteDetail] = useState(null);
  const [contractDetail, setContractDetail] = useState(null);
  const [handoverDetail, setHandoverDetail] = useState(null);
  const [handoverDetailDocs, setHandoverDetailDocs] = useState([]);
  const [loadingHandoverDocs, setLoadingHandoverDocs] = useState(false);
  const [autoAssignPreview, setAutoAssignPreview] = useState(null);
  const [rebalanceModal, setRebalanceModal] = useState(false);
  const [rebalanceTeamId, setRebalanceTeamId] = useState('');
  const [rebalancePreview, setRebalancePreview] = useState(null);
  const [rebalanceError, setRebalanceError] = useState('');
  const [pipeline, setPipeline] = useState(false);
  const [month, setMonth] = useState('');
  const [owner, setOwner] = useState('');
  const tab = params.get('tab') || (context?.sales ? 'overview' : context?.technicalReviewer ? 'technical' : 'handovers');

  const refresh = useCallback(async () => {
    const capabilities = (await api.get('/api/sales/context')).data.data;
    const resources = capabilities.sales ? Object.keys(emptyData) : ['handovers'];
    const results = await Promise.all(resources.map(resource => api.get(`/api/sales/${resource}`)));
    const loaded = { ...emptyData };
    resources.forEach((resource, index) => { loaded[resource] = results[index].data.data; });
    const extra = await Promise.all([
      capabilities.sales ? api.get('/api/sales/pricing-policy') : null,
      capabilities.ceo ? api.get('/api/sales/pricing-delegates') : null,
      capabilities.technicalReviewer ? api.get('/api/sales/technical-reviews') : null,
      capabilities.sales ? api.get('/api/tech-sales/delivery-overview').catch(() => ({ data: { data: {} } })) : null,
      api.get('/api/tech-sales/handovers/ready-for-project').catch(() => ({ data: { data: [] } })),
      capabilities.technicalReviewer ? api.get('/api/tech-sales/technical-reviews/history').catch(() => ({ data: { data: [] } })) : null,
      capabilities.sales ? api.get('/api/sales/organization').catch(() => ({ data: { data: { summary: {}, teams: [], members: [], titleDefinitions: [] } } })) : null,
      capabilities.sales ? api.get('/api/sales/tasks').catch(() => ({ data: { data: [] } })) : null,
      capabilities.sales ? api.get('/api/sales/hr-overview').catch(() => ({ data: { data: { summary: {}, staffingRequests: [], requisitions: [] } } })) : null,
    ]);
    loaded.policy = extra[0]?.data.data;
    loaded.delegates = extra[1]?.data.data || [];
    loaded.technicalReviews = extra[2]?.data.data || [];
    loaded.technicalReviewHistory = extra[5]?.data?.data || [];
    setOrgData(extra[6]?.data?.data || { summary: {}, teams: [], members: [], titleDefinitions: [] });
    setTasksData(extra[7]?.data?.data || []);
    setHrData(extra[8]?.data?.data || { summary: {}, staffingRequests: [], requisitions: [] });
    setDeliveryOverview(extra[3]?.data?.data || {});
    const readyList = extra[4]?.data?.data || [];
    const byHandover = {};
    readyList.forEach(item => { byHandover[item.handoverId] = item; });
    setReadyHandoversMap(byHandover);
    setContext(capabilities);
    setData(loaded);
    return loaded;
  }, []);

  const reload = useCallback(async () => {
    setLoading(true);
    setError('');
    try { await refresh(); }
    catch (failure) { setError(failure.response?.data?.message || 'Không thể tải dữ liệu Kinh doanh. Vui lòng thử lại.'); }
    finally { setLoading(false); }
  }, [refresh]);

  useEffect(() => { reload(); }, [reload, userId]);

  const contractDetailRef = useRef(contractDetail);
  contractDetailRef.current = contractDetail;
  const quoteDetailRef = useRef(quoteDetail);
  quoteDetailRef.current = quoteDetail;
  const customerDetailRef = useRef(customerDetail);
  customerDetailRef.current = customerDetail;
  const techReviewDetailRef = useRef(techReviewDetail);
  techReviewDetailRef.current = techReviewDetail;
  const handoverDetailRef = useRef(handoverDetail);
  handoverDetailRef.current = handoverDetail;

  const loadHandoverDocs = useCallback(async (handoverId, silent = false) => {
    if (!handoverId) {
      setHandoverDetailDocs([]);
      return;
    }
    if (!silent) setLoadingHandoverDocs(true);
    try {
      const res = await api.get(`/api/tech-sales/handovers/${handoverId}/documents`);
      if (handoverDetailRef.current?.id === handoverId) {
        setHandoverDetailDocs(res.data?.data || []);
      }
    } catch {
      if (handoverDetailRef.current?.id === handoverId) {
        setHandoverDetailDocs([]);
      }
    } finally {
      if (!silent) setLoadingHandoverDocs(false);
    }
  }, []);

  useEffect(() => {
    if (handoverDetail?.id) {
      loadHandoverDocs(handoverDetail.id, false);
    } else {
      setHandoverDetailDocs([]);
    }
  }, [handoverDetail?.id, loadHandoverDocs]);

  const downloadHandoverDoc = async (handoverId, doc) => {
    try {
      const res = await api.get(`/api/tech-sales/handovers/${handoverId}/documents/${doc.id}/download`, { responseType: 'blob' });
      const url = URL.createObjectURL(res.data);
      const link = document.createElement('a');
      link.href = url;
      link.download = doc.fileName || 'tai-lieu';
      link.click();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
    } catch {
      setError('Không thể tải xuống tài liệu đính kèm.');
    }
  };

  const deleteHandoverDoc = async (handoverId, doc) => {
    await run(async () => {
      await api.delete(`/api/tech-sales/handovers/${handoverId}/documents/${doc.id}`);
      await loadHandoverDocs(handoverId, true);
    }, `Đã xóa tài liệu "${doc.fileName}".`);
  };

  const isFormPaused = Boolean(modal) || Boolean(provisionHandover) || busy;
  const isFormPausedRef = useRef(isFormPaused);
  isFormPausedRef.current = isFormPaused;
  const inFlightSyncRef = useRef(false);
  const queuedSyncRef = useRef(false);
  const pendingWhilePausedRef = useRef(false);

  const syncRealtime = useCallback(async () => {
    if (inFlightSyncRef.current) {
      queuedSyncRef.current = true;
      return;
    }
    inFlightSyncRef.current = true;
    try {
      const loaded = await refresh();
      const openContractId = contractDetailRef.current?.contract?.id;
      const openQuoteId = quoteDetailRef.current?.quotation?.id;
      const openCustomerId = customerDetailRef.current?.customer?.id;
      const openTechReviewQuoteId = techReviewDetailRef.current?.quotationId;
      const openHandoverId = handoverDetailRef.current?.id;

      const detailTasks = [];
      if (openHandoverId) {
        const refreshedHandover = loaded?.handovers?.find(h => h.id === openHandoverId);
        if (refreshedHandover) setHandoverDetail(refreshedHandover);
        detailTasks.push(loadHandoverDocs(openHandoverId, true));
      }
      if (openContractId) {
        detailTasks.push(
          api.get(`/api/sales/contracts/${openContractId}`)
            .then(res => { if (contractDetailRef.current?.contract?.id === openContractId) setContractDetail(res.data.data); })
            .catch(() => {})
        );
      }
      if (openQuoteId) {
        detailTasks.push(
          api.get(`/api/sales/quotations/${openQuoteId}`)
            .then(res => { if (quoteDetailRef.current?.quotation?.id === openQuoteId) setQuoteDetail(res.data.data); })
            .catch(() => {})
        );
      }
      if (openCustomerId) {
        detailTasks.push(
          api.get(`/api/sales/customers/${openCustomerId}`)
            .then(res => { if (customerDetailRef.current?.customer?.id === openCustomerId) setCustomerDetail(res.data.data); })
            .catch(() => {})
        );
      }
      if (openTechReviewQuoteId && loaded?.technicalReviewHistory) {
        const updatedReview = loaded.technicalReviewHistory.find(r => r.quotationId === openTechReviewQuoteId);
        if (updatedReview) setTechReviewDetail(updatedReview);
      }
      if (detailTasks.length > 0) await Promise.all(detailTasks);
    } catch {
      // Bỏ qua lỗi mạng thoáng qua khi đồng bộ nền
    } finally {
      inFlightSyncRef.current = false;
      if (queuedSyncRef.current) {
        queuedSyncRef.current = false;
        if (!isFormPausedRef.current) syncRealtime();
        else pendingWhilePausedRef.current = true;
      }
    }
  }, [refresh]);

  // Ghi nhận nếu có sự kiện realtime tới trong lúc đang mở form nhập liệu để đồng bộ ngay khi đóng form
  useEffect(() => {
    const markPendingIfPaused = () => {
      if (isFormPausedRef.current) pendingWhilePausedRef.current = true;
    };
    const evts = ['hrm:sales-sync', 'hrm:tech-sync', 'hrm:notification'];
    evts.forEach(ev => window.addEventListener(ev, markPendingIfPaused));
    return () => evts.forEach(ev => window.removeEventListener(ev, markPendingIfPaused));
  }, []);

  useEffect(() => {
    if (!isFormPaused && pendingWhilePausedRef.current) {
      pendingWhilePausedRef.current = false;
      syncRealtime();
    }
  }, [isFormPaused, syncRealtime]);

  useRealtimeSync(syncRealtime, {
    events: ['hrm:sales-sync', 'hrm:tech-sync', 'hrm:notification'],
    refreshOnFocus: true,
    paused: isFormPaused,
    throttleMs: 350,
  });

  const closeModal = () => { setModal(null); setFormError(''); };
  const open = (type, values = {}, extra = {}) => {
    setFormError('');
    setForm(values);
    setModal({ type, ...extra });
  };
  const loadAutoAssignPreview = useCallback(async (teamId = '') => {
    try {
      const res = await api.get('/api/sales/customers/auto-assign-preview', {
        params: teamId ? { teamId } : {},
      });
      setAutoAssignPreview(res.data?.data || null);
    } catch {
      setAutoAssignPreview(null);
    }
  }, []);

  const loadRebalancePreview = useCallback(async (teamId = '') => {
    setRebalanceError('');
    try {
      const res = await api.post('/api/sales/customers/rebalance', {
        teamId: teamId ? Number(teamId) : null,
        dryRun: true,
      });
      setRebalancePreview(res.data?.data || null);
    } catch (failure) {
      setRebalancePreview(null);
      setRebalanceError(failure.response?.data?.message || 'Không tải được phương án cân bằng tải.');
    }
  }, []);

  const openRebalanceModal = () => {
    setRebalanceTeamId('');
    setRebalancePreview(null);
    setRebalanceError('');
    setRebalanceModal(true);
    loadRebalancePreview('');
  };

  const customerForm = row => {
    setAutoAssignPreview(null);
    open('customer', {
      id: row?.id, name: row?.name || '', taxCode: row?.tax_code || '', email: row?.email || '', phone: row?.phone || '',
      address: row?.address || '', source: row?.source || '', notes: row?.notes || '',
      ownerId: row?.owner_id || context.owners.find(person => person.id === userId)?.id || '', active: row ? !!row.active : true, version: row?.version || 0,
      autoAssign: false, assignTeamId: '',
    });
  };
  const opportunityForm = row => open('opportunity', {
    id: row?.id, customerId: row?.customer_id || '', title: row?.title || '', requirements: row?.requirements || '',
    expectedValue: row?.expected_value ?? '', expectedClose: row?.expected_close || '', version: row?.version || 0,
  });
  const productForm = row => open('product', {
    id: row?.id, name: row?.name || '', unit: row?.unit || '', unitPrice: row?.unit_price ?? '', active: row ? !!row.active : true, version: row?.version || 0,
    floorPrice: row?.floor_price ?? '', standardPackage: !!row?.standard_package, standardScope: row?.standard_scope || '',
  });
  const quoteForm = async row => {
    try {
      const detail = row ? (await api.get(`/api/sales/quotations/${row.id}`)).data.data : null;
      open('quotation', {
        opportunityId: row?.opportunity_id || '', validUntil: '', discountAmount: row?.discount_amount || 0, terms: row?.terms || data.policy?.standard_terms || '',
        customScope: !!row?.custom_scope, newTechnology: !!row?.new_technology, resourceException: !!row?.resource_exception,
        exclusiveRights: !!row?.exclusive_rights, strategicException: !!row?.strategic_exception, exceptionNote: row?.exception_note || '',
        technicalDepartmentId: row?.technical_department_id || (context.technicalDepartments?.length === 1 ? context.technicalDepartments[0].id : ''),
        lines: detail ? detail.lines.map(line => ({ productId: line.product_id, description: line.description, quantity: line.quantity, unitPrice: line.unit_price })) : [{ productId: '', description: '', quantity: 1, unitPrice: '' }],
      });
    } catch (failure) { setError(failure.response?.data?.message || 'Không tải được phiên bản báo giá.'); }
  };

  const contractForm = row => open('contract', {
    id: row?.id, quotationId: row?.quotation_id || '', endDate: row?.end_date || '', signer: row?.signer || '',
    implementationNotes: row?.implementation_notes || '', version: row?.version || 0,
  }, { title: row ? `Sửa nháp · ${row.contract_number}` : 'Lập nháp hợp đồng' });
  const inspectContract = async row => {
    try { setContractDetail((await api.get(`/api/sales/contracts/${row.id}`)).data.data); }
    catch (failure) { setError(failure.response?.data?.message || 'Không mở được hồ sơ hợp đồng.'); }
  };

  const transition = (resource, row, action, title, noteRequired = false, description = '') => open('transition', {
    action, version: row.version, note: '', noteRequired, description,
  }, { title, endpoint: `/${resource}/${row.id}/transition` });

  const run = async (operation, success, onSuccess, onError) => {
    if (mutationLock.current) return;
    mutationLock.current = true;
    setBusy(true);
    setFormError('');
    setError('');
    try {
      await operation();
      setNotice(success);
      onSuccess?.();
      try { await refresh(); }
      catch { setError('Đã lưu thay đổi, nhưng chưa tải lại được danh sách. Bấm Làm mới để cập nhật.'); }
    } catch (failure) {
      const message = failure.response?.data?.message || 'Không thể thực hiện thao tác. Vui lòng thử lại.';
      if (onError) onError(message);
      else if (modal) setFormError(message);
      else setError(message);
    } finally { mutationLock.current = false; setBusy(false); }
  };

  const submit = event => {
    event.preventDefault();
    const payload = { ...form };
    let endpoint;
    let method = 'post';
    switch (modal.type) {
      case 'customer':
        endpoint = `/customers${form.id ? `/${form.id}` : ''}`;
        method = form.id ? 'put' : 'post';
        payload.ownerId = form.autoAssign ? null : (form.ownerId || null);
        payload.autoAssign = Boolean(form.autoAssign);
        payload.assignTeamId = form.autoAssign && form.assignTeamId ? Number(form.assignTeamId) : null;
        break;
      case 'contact': endpoint = `/customers/${modal.customerId}/contacts${form.id ? `/${form.id}` : ''}`; method = form.id ? 'put' : 'post'; break;
      case 'opportunity': endpoint = `/opportunities${form.id ? `/${form.id}` : ''}`; method = form.id ? 'put' : 'post'; break;
      case 'activity': endpoint = '/activities'; payload.opportunityId = form.opportunityId || null; break;
      case 'product': endpoint = `/products${form.id ? `/${form.id}` : ''}`; method = form.id ? 'put' : 'post'; break;
      case 'quotation': {
        const now = new Date();
        const today = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')}`;
        if (!form.validUntil || form.validUntil < today) {
          setFormError('Hạn báo giá phải từ hôm nay trở đi.');
          return;
        }
        const subtotal = (form.lines || []).reduce((sum, line) => sum + Number(line.quantity || 0) * Number(line.unitPrice || 0), 0);
        const discountVal = form.discountAmount === '' || form.discountAmount == null ? 0 : Number(form.discountAmount);
        if (discountVal > subtotal) {
          setFormError('Giảm giá toàn báo giá không được vượt quá tổng giá trị các hạng mục.');
          return;
        }
        endpoint = '/quotations';
        payload.discountAmount = discountVal;
        payload.technicalDepartmentId = form.technicalDepartmentId || null;
        break;
      }
      case 'policy': endpoint = '/pricing-policy'; payload.ceoDelegateId = form.ceoDelegateId || null; break;
      case 'technicalReview':
        if (!(Number(form.effortDays) > 0)) {
          setFormError('Ước tính công sức phải lớn hơn 0 ngày công.');
          return;
        }
        endpoint = `/quotations/${modal.quoteId}/technical-review`;
        break;
      case 'contract': {
        const now = new Date();
        const today = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')}`;
        if (!form.endDate || form.endDate < today) {
          setFormError('Ngày kết thúc / gia hạn dự kiến phải từ hôm nay trở đi.');
          return;
        }
        endpoint = `/contracts${form.id ? `/${form.id}` : ''}`;
        method = form.id ? 'put' : 'post';
        break;
      }
      case 'signedContract': {
        const activeContract = data.contracts.find(item => item.id === Number(modal.contractId));
        const activeQuote = activeContract ? data.quotations.find(q => q.id === activeContract.quotation_id) : null;
        const signedDateErr = validateSignedDate(form.signedDate, getSignedDateBounds(activeContract, activeQuote));
        if (signedDateErr) {
          setFormError(signedDateErr);
          return;
        }
        if (!/^https:\/\/\S+/i.test(String(form.fileUrl || '').trim())) {
          setFormError('Liên kết bản hợp đồng đã ký phải bắt đầu bằng https://.');
          return;
        }
        endpoint = `/contracts/${modal.contractId}/signed-copy`;
        break;
      }
      case 'contractConfirm': endpoint = `/contracts/${modal.contractId}/transition`; break;
      case 'handover': {
        const filesToUpload = Array.isArray(form.scopeFiles) ? form.scopeFiles : [];
        const docNote = form.scopeDocNote || '';
        const handoverPayload = { recipientDepartmentId: form.recipientDepartmentId };
        run(async () => {
          const res = await api.post(`/api/sales/contracts/${modal.contractId}/handovers`, handoverPayload);
          const createdHandoverId = res.data?.data;
          if (createdHandoverId && filesToUpload.length > 0) {
            for (const file of filesToUpload) {
              const fd = new FormData();
              fd.append('file', file);
              fd.append('docCategory', 'SCOPE_BRD');
              if (docNote.trim()) fd.append('note', docNote.trim());
              await api.post(`/api/tech-sales/handovers/${createdHandoverId}/documents`, fd, {
                headers: { 'Content-Type': 'multipart/form-data' },
              });
            }
          }
        }, filesToUpload.length > 0 ? `Đã gửi bàn giao kèm ${filesToUpload.length} tài liệu Phạm vi/BRD.` : 'Đã gửi phiếu bàn giao.', () => { closeModal(); setCustomerDetail(null); setContractDetail(null); });
        return;
      }
      case 'transition': endpoint = modal.endpoint; break;
      default: return;
    }
    run(() => api[method](`/api/sales${endpoint}`, payload), 'Đã lưu thay đổi.', () => { closeModal(); setCustomerDetail(null); setContractDetail(null); });
  };

  const inspectCustomer = async row => {
    try { setCustomerDetail((await api.get(`/api/sales/customers/${row.id}`)).data.data); }
    catch (failure) { setError(failure.response?.data?.message || 'Không thể mở hồ sơ khách hàng.'); }
  };
  const inspectQuote = async row => {
    try { setQuoteDetail((await api.get(`/api/sales/quotations/${row.id}`)).data.data); }
    catch (failure) { setError(failure.response?.data?.message || 'Không thể mở báo giá.'); }
  };
  const download = async row => {
    try {
      const response = await api.get(`/api/sales/quotations/${row.id}/pdf`, { responseType: 'blob' });
      const url = URL.createObjectURL(response.data);
      const link = document.createElement('a'); link.href = url; link.download = `Bao-gia-${row.id}-v${row.revision}.pdf`;
      link.click(); setTimeout(() => URL.revokeObjectURL(url), 1000);
    } catch { setError('Không thể tải PDF báo giá. Vui lòng thử lại.'); }
  };
  const actionButton = (title, onClick) => <button type="button" disabled={busy} onClick={onClick} className={buttonClass}>{title}</button>;
  const actions = children => <div className="flex flex-wrap gap-2">{children}</div>;
  const customerColumn = { key: 'customer_name', label: 'Khách hàng' };
  const ownerColumn = { key: 'owner_name', label: 'Phụ trách' };
  const stateColumn = { key: 'status', label: 'Trạng thái', render: row => <Status value={row.status} /> };
  const valueColumn = key => ({ key, label: 'Giá trị (VND)', render: row => money(row[key]) });
  const dateColumn = (key, label) => ({ key, label, render: row => dateText(row[key]) });
  const formatRoutingReasons = (row) => {
    let text = row?.routing_reasons || '';
    if (!text) return '';
    if (row.technical_status === 'APPROVED') {
      text = text.replace(
        'Cần Phòng Công nghệ thẩm định phạm vi, công sức, tiến độ và nguồn lực',
        'Đã qua Phòng Công nghệ thẩm định (Khả thi)'
      );
    } else if (row.technical_status === 'RETURNED') {
      text = text.replace(
        'Cần Phòng Công nghệ thẩm định phạm vi, công sức, tiến độ và nguồn lực',
        'Phòng Công nghệ đã trả về báo giá'
      );
    }
    text = text.replace(/(\d+(?:\.\d+)?)\s*VND/g, (_, num) => `${Math.round(Number(num)).toLocaleString('vi-VN')} VNĐ`);
    text = text.replace(/(\d+(?:\.\d+)?)%/g, (_, num) => `${Number(Number(num).toFixed(2))}%`);
    return text;
  };
  const confirmedContracts = data.contracts.filter(row => row.status === 'CONFIRMED');
  const selectedOwner = context?.manager ? owner : '';
  const filteredOpportunities = data.opportunities.filter(row => !selectedOwner || row.owner_id === Number(selectedOwner));
  const periodContracts = confirmedContracts.filter(row => (!month || row.signed_date?.startsWith(month)) && (!selectedOwner || row.owner_id === Number(selectedOwner)));
  const overdue = data.activities.filter(row => !row.completed_at && new Date(row.due_at) < new Date());

  if (loading) return <div className="p-6" aria-busy="true"><p className="mb-6 text-slate-600">Đang tải không gian Kinh doanh…</p>{[1, 2, 3].map(item => <div key={item} className="mb-3 h-16 animate-pulse rounded-lg bg-slate-200" />)}</div>;
  if (!context) return <div className="p-8"><p role="alert" className="mb-4 text-rose-700">{error}</p><button className={buttonClass} onClick={reload}>Thử lại</button></div>;
  const visibleTabs = context.sales ? Object.keys(tabLabels).filter(key => !['technical', 'technicalHistory'].includes(key)) : context.technicalReviewer ? ['technical', 'technicalHistory', 'handovers'] : ['handovers'];
  const currentTab = visibleTabs.includes(tab) ? tab : visibleTabs[0];
  const isTechHubMode = !context.sales && context.technicalReviewer;
  const techBaseRoute = role === 'giam_doc_phong_ban' ? '/director/tech-projects' : role === 'ceo' ? '/ceo/tech-projects' : '/manager/tech-projects';

  return <>
    {isTechHubMode ? (
      <TechSalesHubView
        role={role}
        currentTab={currentTab}
        setTab={(nextTab) => setParams({ tab: nextTab })}
        data={data}
        readyHandoversMap={readyHandoversMap}
        busy={busy}
        notice={notice}
        setNotice={setNotice}
        error={error}
        onReload={reload}
        onNavigateTechProjects={() => navigate(techBaseRoute)}
        onNavigateProject={(projectId) => navigate(`${techBaseRoute}/${projectId}`)}
        onOpenTechnicalReview={(row) => open('technicalReview', {
          version: row.version,
          approved: true,
          effortDays: '',
          feasibility: '',
          deliveryPlan: '',
          resourceNeeds: '',
          requiresExecutive: false,
          scopeSummary: row.lines.map(line => `${line.description} · ${line.quantity} ${line.unit}`).join('\n'),
        }, { quoteId: row.id, title: `Thẩm định báo giá #${row.id}` })}
        onOpenTechReviewDetail={(row) => setTechReviewDetail(row)}
        onTransitionHandover={(row, action, title, noteRequired) => transition('handovers', row, action, title, noteRequired)}
        onProvisionHandover={(ready) => setProvisionHandover(ready)}
      />
    ) : (
  <div className="mx-auto max-w-[1600px] space-y-6 p-4 sm:p-6">
    <div className="flex flex-wrap items-start justify-between gap-4">
      <div>
        <div className="flex flex-wrap items-center gap-2.5">
          <h1 className="text-2xl font-bold tracking-tight text-slate-900">{context.sales ? 'Phòng Kinh doanh' : context.technicalReviewer ? 'Thẩm định & bàn giao Phòng Công nghệ' : 'Tiếp nhận bàn giao'}</h1>
          {context.sales && context.myCapabilities?.titleLabel && (
            <span className="rounded-full border border-blue-200 bg-blue-50 px-3 py-0.5 text-xs font-semibold text-blue-800">{context.myCapabilities.titleLabel}</span>
          )}
        </div>
        <p className="mt-1 text-sm text-slate-600">{context.sales ? 'Khách hàng, cơ hội, công việc, đội ngũ và tuyển dụng trong một luồng làm việc.' : 'Xác nhận hợp đồng và yêu cầu từ phòng Kinh doanh.'}</p>
      </div>
      <button onClick={reload} disabled={busy} className={buttonClass}><RefreshCw size={16} />Làm mới</button>
    </div>
    <nav aria-label="Nghiệp vụ Kinh doanh" className="flex gap-5 overflow-x-auto border-b border-slate-200">{visibleTabs.map(item => <button key={item} onClick={() => setParams({ tab: item })} className={`whitespace-nowrap border-b-2 pb-3 text-sm font-semibold ${currentTab === item ? 'border-blue-700 text-blue-800' : 'border-transparent text-slate-600 hover:text-blue-700'}`}>{tabLabels[item]}</button>)}</nav>
    {notice && <div role="status" className="flex justify-between gap-4 rounded-lg border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm text-emerald-900">{notice}<button onClick={() => setNotice('')} className="font-semibold">Đóng</button></div>}
    {error && <div role="alert" className="rounded-lg border border-rose-200 bg-rose-50 p-4 text-sm text-rose-800">{error}</div>}

    {currentTab === 'overview' && <div className="space-y-6">
      <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">{[
        ['Khách hàng hoạt động', data.customers.filter(row => row.active).length],
        ['Cơ hội đang theo dõi', data.opportunities.filter(row => !['WON', 'LOST'].includes(row.stage)).length],
        ['Chăm sóc quá hạn', overdue.length],
        ['Báo giá chờ duyệt', data.quotations.filter(row => row.status === 'PENDING_APPROVAL').length],
      ].map(([label, value]) => <div key={label} className="rounded-xl border border-slate-200 bg-white p-5"><p className="text-sm text-slate-600">{label}</p><p className="mt-3 text-3xl font-bold tabular-nums text-slate-900">{value}</p></div>)}</div>
      <section className="space-y-4 rounded-xl border border-slate-200 bg-white p-5">
        <h2 className="font-bold text-slate-900">{context.manager ? 'Kết quả kinh doanh' : 'Kết quả kinh doanh của tôi'}</h2>
        {!context.manager && <p className="text-sm text-slate-600">Bạn chỉ xem kết quả từ các khách hàng được phân công cho mình.</p>}
        <div className={`grid gap-4 ${context.manager ? 'sm:grid-cols-2' : 'sm:max-w-md'}`}><Field label="Kỳ ký hợp đồng"><input type="month" value={month} onChange={event => setMonth(event.target.value)} className={inputClass} /></Field>{context.manager && <Field label="Người phụ trách"><Select value={owner} onChange={event => setOwner(event.target.value)} options={context.owners.map(person => ({ value: person.id, label: person.ho_ten }))} /></Field>}</div>
        <div className="grid gap-4 border-t border-slate-200 pt-4 sm:grid-cols-3">
          <div><p className="text-sm text-slate-600">Giá trị hợp đồng đã ký</p><p className="mt-1 text-xl font-bold text-blue-800">{money(periodContracts.reduce((sum, row) => sum + Number(row.total_amount), 0))}</p></div>
          <div><p className="text-sm text-slate-600">Số hợp đồng trong kỳ</p><p className="mt-1 text-xl font-bold">{periodContracts.length}</p></div>
          <div><p className="text-sm text-slate-600">Tỷ lệ chốt cơ hội đã kết thúc · mọi kỳ</p><p className="mt-1 text-xl font-bold">{(() => { const closed = filteredOpportunities.filter(row => ['WON', 'LOST'].includes(row.stage)); return closed.length ? `${Math.round(closed.filter(row => row.stage === 'WON').length / closed.length * 100)}%` : '—'; })()}</p></div>
        </div>
        <DataTable rows={periodContracts} columns={[{ key: 'contract_number', label: 'Hợp đồng' }, customerColumn, valueColumn('total_amount'), dateColumn('signed_date', 'Ngày ký'), ownerColumn]} empty="Chưa có hợp đồng trong kỳ đã chọn." />
      </section>
      <section className="space-y-4"><h2 className="font-bold text-slate-900">Hợp đồng cần theo dõi gia hạn</h2><p className="text-sm text-slate-600">Lập lịch chăm sóc theo ngày kết thúc và điều khoản đã ký.</p><DataTable rows={[...confirmedContracts].sort((a, b) => a.end_date.localeCompare(b.end_date))} columns={[{ key: 'contract_number', label: 'Hợp đồng' }, customerColumn, dateColumn('end_date', 'Ngày kết thúc / gia hạn'), { key: 'action', label: 'Chăm sóc', render: row => actionButton('Lập lịch', () => open('activity', { customerId: row.customer_id, subject: `Theo dõi gia hạn ${row.contract_number}`, dueAt: `${row.end_date}T09:00`, opportunityId: '', notes: '' })) }]} /></section>
    </div>}

    {currentTab === 'customers' && <section className="space-y-4">
      <Toolbar
        title="Khách hàng & đầu mối"
        onAdd={() => customerForm()}
        extra={context.manager ? (
          <button type="button" disabled={busy} onClick={openRebalanceModal} className={buttonClass}>
            <Sparkles size={16} />Cân bằng tải tự động
          </button>
        ) : null}
      />
      <DataTable rows={data.customers} columns={[{ key: 'name', label: 'Khách hàng', render: row => <button className="text-left font-semibold text-blue-800 hover:underline" onClick={() => inspectCustomer(row)}>{row.name}</button> }, { key: 'tax_code', label: 'Mã số thuế' }, { key: 'email', label: 'Email' }, { key: 'phone', label: 'Điện thoại' }, ownerColumn, { key: 'active', label: 'Tình trạng', render: row => row.active ? 'Hoạt động' : 'Ngừng hoạt động' }, { key: 'action', label: 'Thao tác', render: row => actionButton('Chỉnh sửa', () => customerForm(row)) }]} />
    </section>}

    {currentTab === 'opportunities' && <section className="space-y-4">
      <Toolbar title="Cơ hội bán hàng" onAdd={() => opportunityForm()} extra={actionButton(pipeline ? 'Dạng bảng' : 'Theo giai đoạn', () => setPipeline(!pipeline))} />
      {pipeline && <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-6">{['NEW', 'QUALIFIED', 'PROPOSAL', 'NEGOTIATION', 'WON', 'LOST'].map(stage => <div key={stage} className="rounded-xl border border-slate-200 bg-white p-4"><Status value={stage} /><p className="mt-3 text-2xl font-bold">{data.opportunities.filter(row => row.stage === stage).length}</p><ul className="mt-3 divide-y divide-slate-100">{data.opportunities.filter(row => row.stage === stage).map(row => <li key={row.id} className="py-2 text-sm"><b>{row.title}</b><p className="text-slate-600">{row.customer_name}</p></li>)}</ul></div>)}</div>}
      <DataTable rows={data.opportunities} columns={[{ key: 'title', label: 'Cơ hội' }, customerColumn, valueColumn('expected_value'), dateColumn('expected_close', 'Dự kiến chốt'), { key: 'stage', label: 'Giai đoạn', render: row => <><Status value={row.stage} />{row.loss_reason && <p className="mt-1 text-xs text-slate-600">{row.loss_reason}</p>}</> }, ownerColumn, { key: 'action', label: 'Thao tác', render: row => !['WON', 'LOST'].includes(row.stage) && actions(<>
        {actionButton('Sửa', () => opportunityForm(row))}
        {{ NEW: 'QUALIFIED', QUALIFIED: 'PROPOSAL', PROPOSAL: 'NEGOTIATION' }[row.stage] && actionButton('Chuyển bước', () => transition('opportunities', row, { NEW: 'QUALIFIED', QUALIFIED: 'PROPOSAL', PROPOSAL: 'NEGOTIATION' }[row.stage], 'Chuyển giai đoạn', false, `Chuyển sang ${labels[{ NEW: 'QUALIFIED', QUALIFIED: 'PROPOSAL', PROPOSAL: 'NEGOTIATION' }[row.stage]]}.`))}
        {actionButton('Thất bại', () => transition('opportunities', row, 'LOST', 'Đóng cơ hội thất bại', true))}
      </>) }]} />
    </section>}

    {currentTab === 'activities' && <section className="space-y-4">
      <Toolbar title="Lịch chăm sóc & công việc" onAdd={() => open('activity', { customerId: '', opportunityId: '', subject: '', notes: '', dueAt: '' })} />
      <DataTable rows={data.activities} columns={[{ key: 'subject', label: 'Công việc', render: row => <><b>{row.subject}</b><p className="mt-1 whitespace-pre-wrap text-slate-600">{row.notes}</p></> }, customerColumn, dateColumn('due_at', 'Thời hạn'), ownerColumn, { key: 'state', label: 'Tình trạng', render: row => row.completed_at ? 'Đã hoàn tất' : new Date(row.due_at) < new Date() ? <span className="font-semibold text-rose-700">Quá hạn</span> : 'Sắp tới' }, { key: 'action', label: 'Thao tác', render: row => !row.completed_at && actionButton('Hoàn tất', () => run(() => api.post(`/api/sales/activities/${row.id}/complete`), 'Đã hoàn tất công việc.')) }]} />
    </section>}

    {currentTab === 'products' && <section className="space-y-4">
      <Toolbar title="Danh mục sản phẩm & dịch vụ" onAdd={context.director ? () => productForm() : null} />
      <p className="text-sm text-slate-600">Giám đốc Kinh doanh / CEO quản lý giá niêm yết, giá sàn và phạm vi gói chuẩn.</p>
      <DataTable rows={data.products} columns={[{ key: 'name', label: 'Sản phẩm / dịch vụ' }, { key: 'unit', label: 'Đơn vị' }, valueColumn('unit_price'), { key: 'floor_price', label: 'Giá sàn', render: row => money(row.floor_price) }, { key: 'standard_scope', label: 'Phạm vi chuẩn', render: row => <><p>{row.standard_scope}</p><p className="mt-1 text-blue-800">{row.standard_package ? 'Gói chuẩn' : 'Cần Phòng Công nghệ thẩm định'}</p></> }, { key: 'active', label: 'Tình trạng', render: row => row.active ? 'Đang cung cấp' : 'Ngừng cung cấp' }, { key: 'action', label: 'Thao tác', render: row => context.director && actionButton('Chỉnh sửa', () => productForm(row)) }]} />
    </section>}

    {currentTab === 'quotations' && <section className="space-y-4">
      <Toolbar title="Báo giá theo phiên bản" onAdd={() => quoteForm()} />
      {!data.policy?.enabled && <p role="status" className="rounded-lg border border-blue-200 bg-blue-50 p-4 text-sm text-blue-900">CEO cần công bố hạn mức tại Chính sách giá trước khi trình báo giá mới. Bạn vẫn có thể lưu nháp; báo giá đã duyệt tiếp tục xử lý.</p>}
      <DataTable rows={data.quotations} columns={[{ key: 'revision', label: 'Báo giá', render: row => <button className="font-semibold text-blue-800 hover:underline" onClick={() => inspectQuote(row)}>#{row.id} · v{row.revision}</button> }, customerColumn, { key: 'opportunity_title', label: 'Cơ hội' }, valueColumn('total_amount'), dateColumn('valid_until', 'Hiệu lực đến'), { key: 'approval_level', label: 'Cấp duyệt', render: row => {
        const levelShort = { STANDARD: 'Hệ thống (Gói chuẩn)', MANAGER: 'Trưởng phòng KD', DIRECTOR: 'Giám đốc KD', CEO: 'CEO' }[row.approval_level];
        const isCommerciallyApproved = ['APPROVED', 'SENT', 'ACCEPTED', 'DECLINED', 'SUPERSEDED'].includes(row.status);
        return <div className="space-y-1">
          <p className="font-semibold text-slate-900">{approvalLabels[row.approval_level] || 'Chưa xác định'}</p>
          <div className="flex flex-wrap items-center gap-1">
            {row.technical_status === 'APPROVED' && <span className="inline-block rounded-md bg-teal-50 border border-teal-200 px-1.5 py-0.5 text-[11px] font-semibold text-teal-800">✓ CN đã thẩm định</span>}
            {row.technical_status === 'PENDING' && <span className="inline-block rounded-md bg-amber-50 border border-amber-200 px-1.5 py-0.5 text-[11px] font-semibold text-amber-800">Chờ CN thẩm định</span>}
            {row.technical_status === 'RETURNED' && <span className="inline-block rounded-md bg-rose-50 border border-rose-200 px-1.5 py-0.5 text-[11px] font-semibold text-rose-800">CN trả về</span>}
            {isCommerciallyApproved && levelShort && (
              <span className="inline-block rounded-md bg-emerald-50 border border-emerald-200 px-1.5 py-0.5 text-[11px] font-semibold text-emerald-800">
                ✓ {levelShort} đã duyệt
              </span>
            )}
            {row.status === 'PENDING_APPROVAL' && levelShort && (
              <span className="inline-block rounded-md bg-blue-50 border border-blue-200 px-1.5 py-0.5 text-[11px] font-semibold text-blue-800">
                Chờ {levelShort} duyệt
              </span>
            )}
            {row.status === 'RETURNED' && row.technical_status !== 'RETURNED' && levelShort && (
              <span className="inline-block rounded-md bg-rose-50 border border-rose-200 px-1.5 py-0.5 text-[11px] font-semibold text-rose-800">
                {levelShort} trả về
              </span>
            )}
          </div>
          {row.routing_reasons && <p className="text-xs text-slate-500">{formatRoutingReasons(row)}</p>}
          {['APPROVED', 'RETURNED'].includes(row.technical_status) && (
            <button type="button" onClick={() => inspectQuote(row)} className="inline-flex items-center gap-1 text-xs font-semibold text-blue-700 hover:underline cursor-pointer">
              <Eye size={13} />Xem kết quả thẩm định Công nghệ
            </button>
          )}
        </div>;
      } }, stateColumn, { key: 'action', label: 'Thao tác', render: row => actions(<>
        <button className={buttonClass} onClick={() => download(row)} aria-label={`Tải PDF báo giá ${row.id}`}><Download size={16} />PDF</button>
        {row.status === 'DRAFT' && <>{actionButton('Xác định tuyến duyệt', () => transition('quotations', row, 'SUBMIT', 'Kiểm tra chính sách và chuyển duyệt', false, 'Gói chuẩn đủ điều kiện được hệ thống xác nhận ngay; các trường hợp khác chuyển Phòng Công nghệ hoặc cấp duyệt tương ứng.'))}{actionButton('Gửi trực tiếp theo giá chuẩn', () => transition('quotations', row, 'SEND', 'Ghi nhận gửi báo giá chuẩn', false, 'Chỉ thành công khi hệ thống xác nhận đúng chính sách chuẩn. Xác nhận bạn đã chuyển đúng phiên bản này cho khách hàng.'))}</>}
        {row.can_approve && row.status === 'PENDING_APPROVAL' && <>{actionButton('Duyệt', () => transition('quotations', row, 'APPROVE', 'Duyệt báo giá', false, formatRoutingReasons(row)))}{actionButton('Trả về', () => transition('quotations', row, 'RETURN', 'Trả về báo giá', true))}</>}
        {row.status === 'APPROVED' && actionButton('Ghi nhận đã gửi', () => transition('quotations', row, 'SEND', 'Ghi nhận gửi báo giá', false, 'Xác nhận bạn đã chuyển đúng bản báo giá này cho khách hàng qua kênh trao đổi đã thống nhất.'))}
        {row.status === 'SENT' && <>{actionButton('Chấp thuận', () => transition('quotations', row, 'ACCEPT', 'Khách hàng chấp thuận', true, 'Ghi ngày, kênh trao đổi và căn cứ xác nhận của khách hàng.'))}{actionButton('Từ chối', () => transition('quotations', row, 'DECLINE', 'Khách hàng từ chối'))}</>}
        {row.status !== 'ACCEPTED' && actionButton('Tạo phiên bản', () => quoteForm(row))}
      </>) }]} />
    </section>}

    {currentTab === 'contracts' && <section className="space-y-4">
      <Toolbar title="Hợp đồng thương mại" extra={<button className={primaryClass} onClick={() => contractForm()}>Lập nháp hợp đồng</button>} />
      <p className="rounded-lg bg-blue-50 p-3 text-sm text-blue-900">Nháp → Rà soát → Sẵn sàng ký → Nộp bản ký → Quản lý đối chiếu → Bàn giao. Chỉ hợp đồng đã xác nhận bản ký được tính vào kết quả kinh doanh.</p>
      <DataTable rows={data.contracts} columns={[
        { key: 'contract_number', label: 'Hợp đồng', render: row => <button className="text-left font-semibold text-blue-800 hover:underline" onClick={() => inspectContract(row)}>{row.contract_number}</button> },
        customerColumn, valueColumn('total_amount'), stateColumn,
        {
          key: 'tech_delivery',
          label: 'Tiến độ Công nghệ',
          render: row => {
            const d = deliveryOverview[row.id];
            if (!d) return <span className="text-xs text-slate-400">Chưa mở dự án</span>;
            const tone = d.deliveryHealth === 'DELIVERED' ? 'bg-blue-50 text-blue-800'
              : d.deliveryHealth === 'DELAYED' ? 'bg-rose-50 text-rose-800'
              : d.deliveryHealth === 'AT_RISK' ? 'bg-amber-50 text-amber-800' : 'bg-emerald-50 text-emerald-800';
            return <div className="space-y-1 text-xs">
              <div className="flex items-center gap-1.5">
                <span className="font-mono font-bold text-blue-900">{d.projectCode}</span>
                <span className={`px-1.5 py-0.5 rounded font-bold ${tone}`}>{d.actualProgressPercent}%</span>
              </div>
              <p className="text-[11px] text-slate-500">Sprint KH duyệt: {d.acceptedSprintsCount}/{d.totalSprintsCount}{d.openChangeRequestsCount > 0 ? ` · ${d.openChangeRequestsCount} CR mở` : ''}</p>
            </div>;
          },
        },
        dateColumn('signed_date', 'Ngày ký đã xác nhận'), dateColumn('end_date', 'Kết thúc'), ownerColumn,
        { key: 'action', label: 'Thao tác', render: row => actions(<>
          {row.can_edit && <>{actionButton('Sửa nháp', () => contractForm(row))}{actionButton('Gửi rà soát', () => transition('contracts', row, 'SUBMIT', 'Gửi hợp đồng rà soát'))}</>}
          {row.can_review && <>{actionButton('Thông qua để ký', () => transition('contracts', row, 'APPROVE', 'Rà soát hợp đồng', false, 'Đối chiếu phạm vi, giá trị, tiến độ và điều khoản với báo giá đã chấp thuận trước khi cho phép ký.'))}{actionButton('Trả về', () => transition('contracts', row, 'RETURN', 'Yêu cầu sửa hồ sơ hợp đồng', true))}</>}
          {row.can_submit_signed && actionButton('Nộp bản đã ký', () => open('signedContract', { version: row.version, signedDate: '', customerSigner: row.signer || '', companySigner: '', fileUrl: '' }, { contractId: row.id, title: `Nộp bản ký · ${row.contract_number}` }))}
          {row.can_confirm && <>{actionButton('Đối chiếu và xác nhận', () => open('contractConfirm', { action: 'CONFIRM', version: row.version, note: '', matchesApprovedContent: false, signerAuthorityConfirmed: false, signedCopyVerified: false, fileUrl: row.submitted_file_url, companySigner: row.company_signer, customerSigner: row.submitted_customer_signer }, { contractId: row.id, title: `Xác nhận bản ký · ${row.contract_number}` }))}{actionButton('Trả bản ký', () => transition('contracts', row, 'RETURN_SIGNED', 'Yêu cầu bổ sung bản ký', true))}</>}
          {row.can_revise_quote && actionButton('Cần đổi báo giá', () => transition('contracts', row, 'REQUEST_QUOTE_REVISION', 'Quay lại báo giá để duyệt thay đổi', true, 'Hủy nháp hợp đồng này và đánh dấu báo giá nguồn đã được thay thế. Sau đó tạo phiên bản báo giá mới, trình duyệt và ghi nhận khách chấp thuận lại. Lịch sử được giữ nguyên.'))}
          {row.status === 'CONFIRMED' && actionButton('Bàn giao', () => open('handover', { recipientDepartmentId: '', scopeFiles: [], scopeDocNote: '', scopeFileError: '' }, { contractId: row.id }))}
        </>) },
      ]} />
    </section>}

    {currentTab === 'policy' && <SalesPolicyPanel policy={data.policy} ceo={context.ceo} open={open} />}

    {currentTab === 'technical' && <section className="space-y-4">
      <Toolbar
        title="Báo giá đang chờ Phòng Công nghệ thẩm định"
        extra={<button type="button" onClick={() => setParams({ tab: 'technicalHistory' })} className={buttonClass}><History size={16} />Lịch sử ({(data.technicalReviewHistory || []).length})</button>}
      />
      <DataTable rows={data.technicalReviews || []} empty="Hiện không có báo giá nào đang chờ Phòng Công nghệ thẩm định." columns={[{ key: 'id', label: 'Báo giá', render: row => `#${row.id} · v${row.revision}` }, { key: 'opportunity_title', label: 'Dự án' }, dateColumn('valid_until', 'Hạn báo giá'), { key: 'scope', label: 'Phạm vi', render: row => <div className="space-y-2"><ul>{row.lines.map(line => <li key={line.id}>{line.description} · {line.quantity} {line.unit}</li>)}</ul><p>{row.exception_note}</p><p className="whitespace-pre-wrap">{row.terms}</p></div> }, { key: 'action', label: 'Thao tác', render: row => actionButton('Thẩm định', () => open('technicalReview', { version: row.version, approved: true, effortDays: '', feasibility: '', deliveryPlan: '', resourceNeeds: '', requiresExecutive: false, scopeSummary: row.lines.map(line => `${line.description} · ${line.quantity} ${line.unit}`).join('\n') }, { quoteId: row.id, title: `Thẩm định báo giá #${row.id}` })) }]} />
    </section>}

    {currentTab === 'technicalHistory' && <section className="space-y-4">
      <Toolbar
        title="Lịch sử báo giá Phòng Công nghệ đã thẩm định"
        extra={<button type="button" onClick={() => setParams({ tab: 'technical' })} className={buttonClass}><ArrowLeft size={16} />Quay lại chờ thẩm định ({(data.technicalReviews || []).length})</button>}
      />
      <DataTable
        rows={data.technicalReviewHistory || []}
        empty="Chưa có lịch sử báo giá nào đã thẩm định."
        columns={[
          { key: 'quotationId', label: 'Báo giá', render: row => <span className="font-semibold text-blue-900">#{row.quotationId} · v{row.revision}</span> },
          { key: 'opportunityTitle', label: 'Dự án' },
          { key: 'effortDays', label: 'Công sức', render: row => <span className="font-bold tabular-nums text-slate-900">{row.effortDays} ngày công</span> },
          {
            key: 'approved',
            label: 'Kết luận CN',
            render: row => <div className="space-y-1">
              <span className={`inline-block rounded-md px-2 py-0.5 text-xs font-semibold ${row.approved ? 'bg-emerald-50 text-emerald-800' : 'bg-rose-50 text-rose-800'}`}>
                {row.approved ? 'Khả thi' : 'Trả về'}
              </span>
              {row.requiresExecutive && <span className="block text-[11px] font-semibold text-amber-700">Đề xuất CEO duyệt</span>}
            </div>,
          },
          { key: 'quotationStatus', label: 'Trạng thái báo giá', render: row => <Status value={row.quotationStatus} /> },
          {
            key: 'reviewerName',
            label: 'Người thẩm định',
            render: row => <div className="text-xs"><p className="font-semibold text-slate-800">{row.reviewerName}</p><p className="text-slate-500">{dateText(row.reviewedAt)}</p></div>,
          },
          {
            key: 'details',
            label: 'Chi tiết thẩm định',
            render: row => <button type="button" onClick={() => setTechReviewDetail(row)} className={buttonClass}><Eye size={15} />Xem chi tiết</button>,
          },
        ]}
      />
    </section>}

    {currentTab === 'handovers' && <section className="space-y-4">
      <Toolbar title={context.sales ? 'Theo dõi bàn giao' : 'Phiếu chờ tiếp nhận'} />
      <DataTable rows={data.handovers} columns={[{ key: 'contract_number', label: 'Hợp đồng' }, customerColumn, { key: 'recipient_name', label: 'Phòng nhận' }, valueColumn('total_amount'), stateColumn, { key: 'details', label: 'Thông tin bàn giao', render: row => {
        const ready = readyHandoversMap[row.id];
        const docsCount = ready?.documents?.length || 0;
        return <button type="button" onClick={() => setHandoverDetail(row)} className={buttonClass}>
          <Eye size={15} className="text-blue-700" />
          <span>Xem hồ sơ</span>
          {docsCount > 0 && <span className="ml-0.5 px-1.5 py-0.5 rounded-md bg-blue-50 text-blue-800 text-[11px] font-bold tabular-nums">{docsCount} tệp</span>}
        </button>;
      } }, { key: 'action', label: 'Thao tác', render: row => {
        const ready = readyHandoversMap[row.id];
        const techBase = role === 'giam_doc_phong_ban' ? '/director/tech-projects' : role === 'ceo' ? '/ceo/tech-projects' : '/manager/tech-projects';
        const canOpenTechProject = role === 'ceo' || Boolean(context.technicalReviewer);
        return actions(<>
          {!context.sales && row.status === 'PENDING' && <>{actionButton('Tiếp nhận', () => transition('handovers', row, 'ACCEPT', 'Tiếp nhận bàn giao'))}{actionButton('Yêu cầu bổ sung', () => transition('handovers', row, 'RETURN', 'Yêu cầu bổ sung', true))}</>}
          {context.sales && (
            <label className={`${buttonClass} cursor-pointer`}>
              <Upload size={14} />
              <span>Đính kèm SOW/BRD{ready?.documents?.filter(d => d.originDept === 'SALES').length ? ` (${ready.documents.filter(d => d.originDept === 'SALES').length})` : ''}</span>
              <input
                type="file"
                multiple
                accept=".pdf,.docx,.txt,.md"
                className="sr-only"
                onChange={(e) => {
                  const files = Array.from(e.target.files || []);
                  e.target.value = '';
                  if (files.length === 0) return;
                  const oversized = files.find(f => f.size > 5 * 1024 * 1024);
                  if (oversized) {
                    setError(`Tệp "${oversized.name}" vượt quá giới hạn 5 MB.`);
                    return;
                  }
                  run(async () => {
                    for (const file of files) {
                      const fd = new FormData();
                      fd.append('file', file);
                      fd.append('docCategory', 'SCOPE_BRD');
                      await api.post(`/api/tech-sales/handovers/${row.id}/documents`, fd, {
                        headers: { 'Content-Type': 'multipart/form-data' },
                      });
                    }
                  }, files.length === 1
                    ? `Đã đính kèm tài liệu "${files[0].name}" cho bàn giao ${row.contract_number}.`
                    : `Đã đính kèm ${files.length} tài liệu SOW/BRD cho bàn giao ${row.contract_number}.`);
                }}
              />
            </label>
          )}
          {context.sales && row.status === 'RETURNED' && actionButton('Gửi lại', () => transition('handovers', row, 'RESUBMIT', 'Giải trình và gửi lại bàn giao', true))}
          {context.technicalReviewer && row.status === 'ACCEPTED' && ready && !ready.linkedProjectId && (
            <button type="button" onClick={() => setProvisionHandover(ready)} className={primaryClass}>
              <Sparkles size={15} />Khởi tạo Dự án (AI)
            </button>
          )}
          {ready?.linkedProjectId && canOpenTechProject && (
            <button type="button" onClick={() => navigate(`${techBase}/${ready.linkedProjectId}`)} className={buttonClass}>
              <ExternalLink size={14} />Dự án {ready.linkedProjectCode}
            </button>
          )}
          {ready?.linkedProjectId && !canOpenTechProject && context.sales && (
            <button
              type="button"
              onClick={() => setParams({ tab: 'delivery' })}
              title={`Dự án ${ready.linkedProjectCode} đang triển khai tại Phòng Công nghệ — bấm để theo dõi tại tab Nghiệm thu Sprint & CR`}
              className="inline-flex items-center gap-1.5 rounded-lg border border-emerald-200 bg-emerald-50 px-2.5 py-1.5 text-xs font-semibold text-emerald-800 hover:bg-emerald-100 transition cursor-pointer"
            >
              <CheckCircle2 size={14} />
              <span>Đã mở {ready.linkedProjectCode} · Sprint &amp; CR</span>
            </button>
          )}
        </>);
      } }]} />
    </section>}

    {currentTab === 'delivery' && <SalesSprintAndCrTab contracts={confirmedContracts} deliveryOverview={deliveryOverview} onChanged={refresh} />}
    {currentTab === 'tasks' && (
      <SalesTasksTab
        tasks={tasksData}
        orgData={orgData}
        data={data}
        context={context}
        userId={userId}
        busy={busy}
        onRun={run}
      />
    )}
    {currentTab === 'organization' && (
      <SalesOrganizationTab
        orgData={orgData}
        context={context}
        busy={busy}
        onRun={run}
      />
    )}
    {currentTab === 'hr' && (
      <SalesHrTab
        hrData={hrData}
        orgData={orgData}
        context={context}
        busy={busy}
        onRun={run}
        onNavigateRecruitment={() => navigate(role === 'ceo' ? '/ceo/recruitment/requisitions' : role === 'giam_doc_phong_ban' ? '/director/recruitment/requisitions' : '/manager/recruitment/requisitions')}
      />
    )}
  </div>
    )}

    {customerDetail && !modal && <Dialog title={customerDetail.customer.name} onClose={() => setCustomerDetail(null)}>
      <div className="space-y-5">
        <div className="grid gap-3 text-sm sm:grid-cols-2"><p>Email · {customerDetail.customer.email || '—'}</p><p>Điện thoại · {customerDetail.customer.phone || '—'}</p><p>Địa chỉ · {customerDetail.customer.address || '—'}</p><p>Nguồn · {customerDetail.customer.source || '—'}</p></div>
        <p className="whitespace-pre-wrap text-sm text-slate-700">{customerDetail.customer.notes}</p>
        <Toolbar title="Người liên hệ" onAdd={() => open('contact', { name: '', jobTitle: '', email: '', phone: '' }, { customerId: customerDetail.customer.id })} />
        <DataTable rows={customerDetail.contacts} columns={[{ key: 'name', label: 'Họ tên' }, { key: 'job_title', label: 'Chức vụ' }, { key: 'email', label: 'Email' }, { key: 'phone', label: 'Điện thoại' }, { key: 'action', label: 'Thao tác', render: row => actionButton('Sửa', () => open('contact', { id: row.id, name: row.name, jobTitle: row.job_title || '', email: row.email || '', phone: row.phone || '' }, { customerId: customerDetail.customer.id })) }]} />
        <h3 className="font-bold">Lịch sử làm việc</h3>
        <ol className="space-y-3 border-l-2 border-blue-100 pl-4">{customerDetail.events.map(event => <li key={event.id} className="text-sm"><p className="font-semibold">{event.entity_type} · {event.action}</p><p className="text-slate-600">{event.actor_name} · {dateText(event.created_at)}</p><p>{event.details}</p></li>)}</ol>
      </div>
    </Dialog>}

    {contractDetail && !modal && <Dialog title={contractDetail.contract.contract_number} onClose={() => setContractDetail(null)}><ContractDetail detail={contractDetail} delivery={deliveryOverview[contractDetail.contract.id]} /></Dialog>}

    {quoteDetail && <Dialog title={`Báo giá #${quoteDetail.quotation.id} · phiên bản ${quoteDetail.quotation.revision}`} onClose={() => setQuoteDetail(null)}>
      <div className="mb-4"><QuoteRoutingDetail detail={quoteDetail} /></div>
      <div className="space-y-4"><Status value={quoteDetail.quotation.status} /><DataTable rows={quoteDetail.lines} columns={[{ key: 'description', label: 'Hạng mục' }, { key: 'quantity', label: 'Số lượng' }, { key: 'unit', label: 'Đơn vị' }, valueColumn('unit_price')]} /><p>Giảm giá · {money(quoteDetail.quotation.discount_amount)}</p><p className="text-lg font-bold text-blue-800">Tổng thanh toán · {money(quoteDetail.quotation.total_amount)}</p><p className="whitespace-pre-wrap text-sm">{quoteDetail.quotation.terms}</p>{quoteDetail.quotation.decision_note && <p className="rounded-lg bg-blue-50 p-3 text-sm">Ghi chú · {quoteDetail.quotation.decision_note}</p>}</div>
    </Dialog>}

    {modal && <Dialog title={modal.title || `${form.id ? 'Chỉnh sửa' : 'Thêm'} ${formTitles[modal.type]}`} busy={busy} onClose={closeModal}>
      <form onSubmit={submit} className="space-y-5">
        {modal.type === 'technicalReview' && (
          <PreSalesCapacityCard
            quotationId={modal.quoteId}
            effortDays={form.effortDays}
            onCapacityLoaded={handlePreSalesCapacityLoaded}
            selectedEngineerIds={selectedPreSalesEngIds}
            onToggleEngineer={togglePreSalesEngineer}
            onSelectEngineerIds={setSelectedPreSalesEngIds}
          />
        )}
        <SalesFormFields
          type={modal.type}
          form={form}
          setForm={setForm}
          data={data}
          context={context}
          teams={orgData?.teams || []}
          autoAssignPreview={autoAssignPreview}
          onLoadAutoAssignPreview={loadAutoAssignPreview}
          preSalesCapacity={preSalesCapacity}
          selectedEngineerIds={selectedPreSalesEngIds}
          contractId={modal.contractId}
        />
        {formError && <p role="alert" className="rounded-lg border border-rose-200 bg-rose-50 p-3 text-sm text-rose-800">{formError}</p>}
        <div className="flex justify-end gap-3 border-t border-slate-200 pt-4"><button type="button" className={buttonClass} disabled={busy} onClick={closeModal}>Hủy</button><button type="submit" disabled={busy} className={primaryClass}>{busy ? 'Đang lưu…' : 'Xác nhận'}<ArrowRight size={16} /></button></div>
      </form>
    </Dialog>}

    {rebalanceModal && (
      <Dialog title="Cân bằng tải khách hàng tự động" busy={busy} onClose={() => setRebalanceModal(false)}>
        <div className="space-y-4">
          <p className="text-sm text-slate-600">
            Hệ thống tự động chọn các khách hàng ở giai đoạn đầu (chưa ký hợp đồng xác nhận / chưa đàm phán cuối) của nhân sự vượt ngưỡng <b>max_active_customers</b> để điều chuyển sang nhân sự còn trống tải ít nhất.
          </p>
          <Field label="Phạm vi cân bằng (tùy chọn theo nhóm)">
            <Select
              value={rebalanceTeamId}
              onChange={event => {
                const nextTeam = event.target.value;
                setRebalanceTeamId(nextTeam);
                loadRebalancePreview(nextTeam);
              }}
              options={(orgData?.teams || []).filter(t => t.active).map(t => ({ value: String(t.id), label: `${t.code} · ${t.name}` }))}
            />
          </Field>
          {rebalanceError && <p role="alert" className="rounded-lg border border-rose-200 bg-rose-50 p-3 text-sm text-rose-800">{rebalanceError}</p>}
          {rebalancePreview && (
            <div className="space-y-3">
              <p className="rounded-lg border border-blue-200 bg-blue-50 px-3.5 py-2.5 text-sm font-medium text-blue-900">
                {rebalancePreview.message}
              </p>
              {rebalancePreview.transfers?.length > 0 && (
                <DataTable
                  rows={rebalancePreview.transfers.map(item => ({ ...item, id: item.customerId }))}
                  columns={[
                    { key: 'customerName', label: 'Khách hàng' },
                    { key: 'fromOwnerName', label: 'Chuyển từ', render: row => <span>{row.fromOwnerName} <span className="text-xs text-slate-500">({row.fromLoad})</span></span> },
                    { key: 'toOwnerName', label: 'Chuyển sang', render: row => <span className="font-semibold text-blue-800">{row.toOwnerName} <span className="text-xs font-normal text-slate-500">({row.toLoad})</span></span> },
                  ]}
                />
              )}
            </div>
          )}
          <div className="flex justify-end gap-3 border-t border-slate-200 pt-4">
            <button type="button" className={buttonClass} disabled={busy} onClick={() => setRebalanceModal(false)}>Đóng</button>
            <button
              type="button"
              className={primaryClass}
              disabled={busy || !rebalancePreview?.transferCount}
              onClick={() => run(
                () => api.post('/api/sales/customers/rebalance', {
                  teamId: rebalanceTeamId ? Number(rebalanceTeamId) : null,
                  dryRun: false,
                }),
                `Đã tự động điều chuyển ${rebalancePreview?.transferCount || 0} khách hàng để cân bằng tải.`,
                () => setRebalanceModal(false),
                setRebalanceError,
              )}
            >
              {busy ? 'Đang điều chuyển…' : `Thực hiện phân bổ (${rebalancePreview?.transferCount || 0})`}
              <ArrowRight size={16} />
            </button>
          </div>
        </div>
      </Dialog>
    )}

    <ProvisionProjectFromHandoverModal
      isOpen={Boolean(provisionHandover)}
      onClose={() => setProvisionHandover(null)}
      handover={provisionHandover}
      onProvisioned={(created) => {
        refresh();
        if (created?.id) {
          const techBase = role === 'giam_doc_phong_ban' ? '/director/tech-projects' : '/manager/tech-projects';
          navigate(`${techBase}/${created.id}`);
        }
      }}
    />

    {techReviewDetail && createPortal(
      <div
        data-tech-modal="true"
        className="fixed inset-0 z-[10000] flex items-center justify-center p-4 bg-slate-900/60 backdrop-blur-xs overflow-y-auto"
      >
        <div
          role="dialog"
          aria-modal="true"
          onClick={(e) => e.stopPropagation()}
          className="bg-white rounded-2xl shadow-2xl w-full max-w-2xl border border-slate-200 overflow-hidden my-auto flex flex-col max-h-[90vh]"
        >
          <div className="px-6 py-4 border-b border-slate-200 bg-slate-50/70 flex items-start justify-between gap-4 shrink-0">
            <div className="space-y-1">
              <div className="flex items-center gap-2 flex-wrap">
                <span className="font-mono text-xs font-bold px-2.5 py-0.5 rounded-lg bg-[#0F2557] text-white">
                  Báo giá #{techReviewDetail.quotationId} · v{techReviewDetail.revision}
                </span>
                <span className={`text-xs font-bold px-2.5 py-0.5 rounded-full ${techReviewDetail.approved ? 'bg-emerald-50 text-emerald-800 border border-emerald-200' : 'bg-rose-50 text-rose-800 border border-rose-200'}`}>
                  {techReviewDetail.approved ? 'Kết luận: Khả thi' : 'Kết luận: Trả về'}
                </span>
                <Status value={techReviewDetail.quotationStatus} />
                {techReviewDetail.requiresExecutive && (
                  <span className="text-xs font-bold px-2.5 py-0.5 rounded-full bg-amber-50 text-amber-800 border border-amber-200">
                    Đề xuất CEO duyệt
                  </span>
                )}
              </div>
              <h2 className="text-base font-extrabold text-slate-900">{techReviewDetail.opportunityTitle}</h2>
            </div>
            <button
              type="button"
              onClick={() => setTechReviewDetail(null)}
              className="p-1.5 rounded-lg text-slate-500 hover:text-slate-900 hover:bg-slate-200/70 cursor-pointer"
              aria-label="Đóng"
            >
              <X size={18} />
            </button>
          </div>

          <div className="p-6 overflow-y-auto space-y-4 text-sm">
            <div className="grid grid-cols-1 sm:grid-cols-3 gap-3 text-xs">
              <div className="rounded-xl bg-blue-50/70 border border-blue-200 p-3">
                <span className="text-slate-500 block">Ước tính công sức</span>
                <strong className="text-base font-extrabold text-[#0F2557] tabular-nums">{techReviewDetail.effortDays} ngày công</strong>
              </div>
              <div className="rounded-xl bg-slate-50 border border-slate-200 p-3">
                <span className="text-slate-500 block">Người thẩm định</span>
                <strong className="text-slate-900 block mt-0.5">{techReviewDetail.reviewerName}</strong>
              </div>
              <div className="rounded-xl bg-slate-50 border border-slate-200 p-3 tabular-nums">
                <span className="text-slate-500 block">Thời điểm thẩm định</span>
                <strong className="text-slate-900 block mt-0.5">{dateText(techReviewDetail.reviewedAt)}</strong>
                {techReviewDetail.validUntil && <span className="text-[11px] text-slate-500">Hạn báo giá: {dateText(techReviewDetail.validUntil)}</span>}
              </div>
            </div>

            {techReviewDetail.scopeItems?.length > 0 && (
              <div className="rounded-xl border border-slate-200 bg-slate-50/70 p-4 space-y-1.5">
                <h3 className="text-xs font-extrabold uppercase tracking-wide text-slate-600">Phạm vi báo giá</h3>
                <ul className="list-disc pl-5 space-y-1 text-sm text-slate-800">
                  {techReviewDetail.scopeItems.map((it, idx) => <li key={idx}>{it}</li>)}
                </ul>
              </div>
            )}

            <div className="rounded-xl border border-slate-200 bg-white p-4 space-y-1.5">
              <h3 className="text-xs font-extrabold uppercase tracking-wide text-slate-600">Đánh giá tính khả thi / lý do trả về</h3>
              <p className="whitespace-pre-wrap text-slate-800 leading-relaxed">{techReviewDetail.feasibility || '—'}</p>
            </div>

            <div className="rounded-xl border border-slate-200 bg-white p-4 space-y-1.5">
              <h3 className="text-xs font-extrabold uppercase tracking-wide text-slate-600">Tiến độ và điều kiện triển khai</h3>
              <p className="whitespace-pre-wrap text-slate-800 leading-relaxed">{techReviewDetail.deliveryPlan || '—'}</p>
            </div>

            <div className="rounded-xl border border-slate-200 bg-white p-4 space-y-1.5">
              <h3 className="text-xs font-extrabold uppercase tracking-wide text-slate-600">Nhân sự, công nghệ, bản quyền và chi phí cần thiết</h3>
              <p className="whitespace-pre-wrap text-slate-800 leading-relaxed">{techReviewDetail.resourceNeeds || '—'}</p>
            </div>
          </div>

          <div className="px-6 py-3.5 border-t border-slate-200 bg-slate-50/70 flex justify-end shrink-0">
            <button
              type="button"
              onClick={() => setTechReviewDetail(null)}
              className={primaryClass}
            >
              Đóng
            </button>
          </div>
        </div>
      </div>,
      document.body
    )}

    {handoverDetail && createPortal(
      <div
        data-tech-modal="true"
        className="fixed inset-0 z-[10000] flex items-center justify-center p-4 bg-slate-900/60 backdrop-blur-xs overflow-y-auto"
      >
        <div
          role="dialog"
          aria-modal="true"
          aria-labelledby="sales-handover-detail-title"
          onClick={(e) => e.stopPropagation()}
          className="bg-white rounded-2xl shadow-2xl w-full max-w-2xl border border-slate-200 overflow-hidden my-auto flex flex-col max-h-[90vh]"
        >
          <div className="px-6 py-4 border-b border-slate-200 bg-slate-50/80 flex items-start justify-between gap-4 shrink-0">
            <div className="space-y-1">
              <div className="flex items-center gap-2 flex-wrap">
                <span className="font-mono text-xs font-extrabold px-2.5 py-0.5 rounded-lg bg-[#0F2557] text-white">
                  {handoverDetail.contract_number}
                </span>
                <Status value={handoverDetail.status} />
              </div>
              <h2 id="sales-handover-detail-title" className="text-base font-extrabold text-slate-900">
                Hồ sơ bàn giao · {handoverDetail.customer_name}
              </h2>
            </div>
            <button
              type="button"
              onClick={() => setHandoverDetail(null)}
              className="p-1.5 rounded-lg text-slate-500 hover:text-slate-900 hover:bg-slate-200/70 transition cursor-pointer"
              aria-label="Đóng"
            >
              <X size={18} />
            </button>
          </div>

          <div className="p-6 overflow-y-auto space-y-4 text-sm">
            <div className="grid grid-cols-1 sm:grid-cols-3 gap-3 text-xs">
              <div className="rounded-xl bg-blue-50/70 border border-blue-200 p-3">
                <span className="text-slate-500 block">Giá trị hợp đồng</span>
                <strong className="text-base font-extrabold text-[#0F2557] tabular-nums mt-0.5 block">
                  {money(handoverDetail.total_amount)}
                </strong>
              </div>
              <div className="rounded-xl bg-slate-50 border border-slate-200 p-3">
                <span className="text-slate-500 block">Liên hệ khách hàng</span>
                <span className="flex items-center gap-1 font-semibold text-slate-800 mt-1 truncate">
                  <Mail size={12} className="text-slate-400 shrink-0" />
                  <span className="truncate">{handoverDetail.customer_email || '—'}</span>
                </span>
                <span className="flex items-center gap-1 text-slate-600 mt-0.5">
                  <Phone size={12} className="text-slate-400 shrink-0" />
                  <span>{handoverDetail.customer_phone || '—'}</span>
                </span>
              </div>
              <div className="rounded-xl bg-slate-50 border border-slate-200 p-3">
                <span className="text-slate-500 block">Phòng nhận</span>
                <strong className="text-slate-900 block mt-1">{handoverDetail.recipient_name}</strong>
                {handoverDetail.file_url && (
                  <a
                    href={handoverDetail.file_url}
                    target="_blank"
                    rel="noreferrer"
                    className="inline-flex items-center gap-1 text-blue-700 hover:underline font-bold mt-1"
                  >
                    <FileText size={12} />
                    <span>Mở hợp đồng đã ký</span>
                  </a>
                )}
              </div>
            </div>

            {/* Tài liệu SOW / BRD & SRS đính kèm */}
            <div className="rounded-xl border border-indigo-200 bg-indigo-50/40 p-4 space-y-2.5">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h3 className="text-xs font-extrabold uppercase tracking-wide text-[#0F2557] flex items-center gap-1.5">
                  <Paperclip size={13} className="text-indigo-600" />
                  <span>Tài liệu Phụ lục Phạm vi / BRD &amp; SRS đính kèm ({handoverDetailDocs.length})</span>
                </h3>
                {context.sales && (
                  <label className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-[#1E3A8A] hover:bg-blue-800 text-white text-[11px] font-bold transition cursor-pointer">
                    <Upload size={12} />
                    <span>Thêm SOW/BRD</span>
                    <input
                      type="file"
                      multiple
                      accept=".pdf,.docx,.txt,.md"
                      className="sr-only"
                      onChange={(e) => {
                        const files = Array.from(e.target.files || []);
                        e.target.value = '';
                        if (files.length === 0) return;
                        const oversized = files.find(f => f.size > 5 * 1024 * 1024);
                        if (oversized) {
                          setError(`Tệp "${oversized.name}" vượt quá giới hạn 5 MB.`);
                          return;
                        }
                        run(async () => {
                          for (const file of files) {
                            const fd = new FormData();
                            fd.append('file', file);
                            fd.append('docCategory', 'SCOPE_BRD');
                            await api.post(`/api/tech-sales/handovers/${handoverDetail.id}/documents`, fd, {
                              headers: { 'Content-Type': 'multipart/form-data' },
                            });
                          }
                          await loadHandoverDocs(handoverDetail.id, true);
                        }, `Đã đính kèm thêm ${files.length} tài liệu SOW/BRD.`);
                      }}
                    />
                  </label>
                )}
              </div>

              {loadingHandoverDocs ? (
                <p className="text-xs text-slate-500">Đang tải danh sách tài liệu…</p>
              ) : handoverDetailDocs.length === 0 ? (
                <p className="text-xs text-slate-500">
                  Chưa có tài liệu Phụ lục Phạm vi / BRD đính kèm cho phiếu bàn giao này.
                </p>
              ) : (
                <ul className="space-y-1.5">
                  {handoverDetailDocs.map((doc) => (
                    <li
                      key={doc.id}
                      className="flex flex-wrap items-center justify-between gap-2 rounded-lg bg-white border border-indigo-100 px-3 py-2 text-xs"
                    >
                      <div className="flex items-center gap-2 min-w-0">
                        <FileText size={14} className="text-indigo-600 shrink-0" />
                        <span
                          className={`px-2 py-0.5 rounded-md text-[10px] font-bold whitespace-nowrap ${
                            doc.originDept === 'SALES'
                              ? 'bg-blue-50 text-blue-800 border border-blue-200'
                              : 'bg-emerald-50 text-emerald-800 border border-emerald-200'
                          }`}
                        >
                          {doc.originDept === 'SALES' ? 'Kinh doanh · BRD/SOW' : 'Công nghệ · SRS'}
                        </span>
                        <span className="font-semibold text-slate-900 truncate" title={doc.fileName}>{doc.fileName}</span>
                        {doc.scannedPdf ? (
                          <span className="text-[10px] font-bold text-amber-700 whitespace-nowrap">(PDF scan)</span>
                        ) : (
                          <span className="text-[11px] text-slate-500 whitespace-nowrap tabular-nums">
                            ({Number(doc.extractedCharCount || 0).toLocaleString('vi-VN')} ký tự AI)
                          </span>
                        )}
                      </div>
                      <div className="flex items-center gap-1.5 shrink-0">
                        <button
                          type="button"
                          onClick={() => downloadHandoverDoc(handoverDetail.id, doc)}
                          className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-slate-100 hover:bg-blue-50 text-[#0F2557] font-bold transition cursor-pointer"
                        >
                          <Download size={12} />
                          <span>Tải về</span>
                        </button>
                        {context.sales && doc.originDept === 'SALES' && (
                          <button
                            type="button"
                            disabled={busy}
                            onClick={() => deleteHandoverDoc(handoverDetail.id, doc)}
                            className="p-1.5 rounded-lg text-slate-400 hover:text-rose-600 hover:bg-rose-50 transition cursor-pointer"
                            title="Xóa tài liệu"
                            aria-label={`Xóa tài liệu ${doc.fileName}`}
                          >
                            <Trash2 size={13} />
                          </button>
                        )}
                      </div>
                    </li>
                  ))}
                </ul>
              )}
            </div>

            <div className="rounded-xl border border-slate-200 bg-white p-4 space-y-1.5">
              <h3 className="text-xs font-extrabold uppercase tracking-wide text-slate-500">Phạm vi đã ký kết</h3>
              <p className="whitespace-pre-wrap text-slate-800 leading-relaxed">{handoverDetail.scope || '—'}</p>
            </div>

            <div className="rounded-xl border border-slate-200 bg-white p-4 space-y-1.5">
              <h3 className="text-xs font-extrabold uppercase tracking-wide text-slate-500">Mốc triển khai &amp; Nghiệm thu</h3>
              <p className="whitespace-pre-wrap text-slate-800 leading-relaxed">{handoverDetail.milestones || '—'}</p>
            </div>

            <div className="rounded-xl border border-slate-200 bg-white p-4 space-y-1.5">
              <h3 className="text-xs font-extrabold uppercase tracking-wide text-slate-500">Điều khoản thanh toán</h3>
              <p className="whitespace-pre-wrap text-slate-800 leading-relaxed">{handoverDetail.payment_terms || '—'}</p>
            </div>

            {handoverDetail.response_note && (
              <div className="rounded-xl border border-blue-200 bg-blue-50/50 p-4 space-y-1">
                <h3 className="text-xs font-extrabold uppercase tracking-wide text-blue-800">Phản hồi bàn giao</h3>
                <p className="whitespace-pre-wrap text-slate-800">{handoverDetail.response_note}</p>
              </div>
            )}
          </div>

          <div className="px-6 py-3.5 border-t border-slate-200 bg-slate-50/80 flex justify-end shrink-0">
            <button
              type="button"
              onClick={() => setHandoverDetail(null)}
              className={primaryClass}
            >
              Đóng
            </button>
          </div>
        </div>
      </div>,
      document.body
    )}
  </>;
}

function Toolbar({ title, onAdd, extra }) {
  return <div className="flex flex-wrap items-center justify-between gap-3"><h2 className="flex items-center gap-2 font-bold text-slate-900"><Building2 size={18} className="text-blue-700" />{title}</h2><div className="flex gap-2">{extra}{onAdd && <button onClick={onAdd} className={primaryClass}><Plus size={16} />Thêm mới</button>}</div></div>;
}
