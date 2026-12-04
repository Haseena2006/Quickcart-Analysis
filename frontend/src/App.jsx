import { lazy, Suspense, useCallback, useEffect, useRef, useState } from 'react';
import {
  Activity, AlertCircle, BarChart3, Bell, CalendarDays, CheckCircle2,
  ChevronDown, ChevronLeft, ChevronRight, Download, Eye, EyeOff, FileText,
  KeyRound, LayoutDashboard, LogOut, Menu, Package, Pencil, Plus, RefreshCw,
  Search, Settings, ShieldCheck, ShoppingBag, Sparkles, Tag, Trash2,
  TrendingUp, Upload, UserCircle, Users, X
} from 'lucide-react';
import api, { connectLiveEvents } from './api';

const AnalyticsCharts = lazy(() => import('./AnalyticsCharts'));
const palette = ['#7667e8', '#31b6a0', '#f3a64a', '#5b9bea', '#e27b9b', '#8a98ad'];
const navGroups = [
  { label: 'WORKSPACE', items: [['Overview', LayoutDashboard]] },
  { label: 'MANAGEMENT', items: [['Orders', ShoppingBag], ['Products', Package], ['Customers', Users], ['Categories', Tag]] },
  { label: 'INSIGHTS', items: [['Analytics', BarChart3], ['Reports', FileText]] },
  { label: 'SYSTEM', items: [['Notifications', Bell], ['Settings', Settings], ['Account', UserCircle]] }
];
const money = value => new Intl.NumberFormat('en-IN', {
  style: 'currency', currency: 'INR', maximumFractionDigits: 0
}).format(Number(value || 0));
const dateFmt = value => value ? new Date(value).toLocaleDateString('en-IN', {
  day: '2-digit', month: 'short', year: 'numeric'
}) : '—';
const localToday = () => {
  const date = new Date();
  date.setMinutes(date.getMinutes() - date.getTimezoneOffset());
  return date.toISOString().slice(0, 10);
};

export default function App() {
  const [token, setToken] = useState(localStorage.getItem('qc_token'));
  const [user, setUser] = useState(null);
  const [authReady, setAuthReady] = useState(() => !localStorage.getItem('qc_token'));
  const [authMode, setAuthMode] = useState('login');
  const [authError, setAuthError] = useState('');
  const [busy, setBusy] = useState(false);
  const [showPassword, setShowPassword] = useState(false);
  const [page, setPage] = useState('Overview');
  const [collapsed, setCollapsed] = useState(false);
  const [mobileNav, setMobileNav] = useState(false);
  const [overview, setOverview] = useState(null);
  const [orders, setOrders] = useState([]);
  const [products, setProducts] = useState([]);
  const [categories, setCategories] = useState([]);
  const [customers, setCustomers] = useState([]);
  const [unknownCustomers, setUnknownCustomers] = useState([]);
  const [customerLoadState, setCustomerLoadState] = useState({ mode: null, status: 'loading' });
  const refreshRequestId = useRef(0);
  const [loading, setLoading] = useState(false);
  const [workspaceError, setWorkspaceError] = useState('');
  const [live, setLive] = useState(false);
  const [toast, setToast] = useState('');
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState('All');
  const [period, setPeriod] = useState('7 days');
  const [demoMode, setDemoMode] = useState(false);
  const [dateFrom, setDateFrom] = useState('');
  const [dateTo, setDateTo] = useState('');
  const [notifications, setNotifications] = useState([]);
  const [modal, setModal] = useState('');
  const [editing, setEditing] = useState(null);
  const [categoryEditing, setCategoryEditing] = useState(null);
  const [categoryForm, setCategoryForm] = useState({ name: '' });
  const [customerEditing, setCustomerEditing] = useState(null);
  const [customerForm, setCustomerForm] = useState({ name: '', email: '', address: '' });
  const [orderForm, setOrderForm] = useState({
    customerName: '', category: '', amount: '', status: 'COMPLETED', orderDate: localToday()
  });
  const [productForm, setProductForm] = useState({ name: '', sku: '', category: '', price: '', stock: '' });
  const [profileName, setProfileName] = useState('');
  const [currentPassword, setCurrentPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [orderPage, setOrderPage] = useState(0);
  const [selectedOrder, setSelectedOrder] = useState(null);
  const [requestedOrder, setRequestedOrder] = useState(null);
  const [orderDetailState, setOrderDetailState] = useState('idle');
  const [orderDetailError, setOrderDetailError] = useState('');
  const [returnPage, setReturnPage] = useState('Orders');
  const [importType, setImportType] = useState('');
  const [importFile, setImportFile] = useState(null);
  const [importPreview, setImportPreview] = useState(null);
  const [importBusy, setImportBusy] = useState(false);
  const [importError, setImportError] = useState('');
  const [categoryRecoveryBusy, setCategoryRecoveryBusy] = useState(false);
  const [starterCategoriesAvailable, setStarterCategoriesAvailable] = useState(false);

  const notify = useCallback(message => {
    setToast(message);
    window.clearTimeout(notify.timer);
    notify.timer = window.setTimeout(() => setToast(''), 3200);
  }, []);

  const logout = useCallback(() => {
    localStorage.removeItem('qc_token');
    localStorage.removeItem('qc_user');
    setToken(null);
    setUser(null);
    setOverview(null);
    setOrders([]);
    setProducts([]);
    setCategories([]);
    setCustomers([]);
    setUnknownCustomers([]);
    setCustomerLoadState({ mode: false, status: 'loading' });
    setWorkspaceError('');
    setNotifications([]);
    setSearch('');
    setStatusFilter('All');
    setAuthReady(true);
    setLive(false);
    setDemoMode(false);
    setPage('Overview');
  }, []);

  function changeDataMode(nextMode) {
    if (nextMode === demoMode) return;
    refreshRequestId.current += 1;
    setLoading(true);
    setWorkspaceError('');
    setOverview(null);
    setOrders([]);
    setProducts([]);
    setCustomers([]);
    setUnknownCustomers([]);
    setCustomerLoadState({ mode: nextMode, status: 'loading' });
    setDemoMode(nextMode);
  }

  const refresh = useCallback(async (silent = false) => {
    const requestId = ++refreshRequestId.current;
    if (!silent) {
      setLoading(true);
      setWorkspaceError('');
      setCustomerLoadState({ mode: demoMode, status: 'loading' });
    }
    try {
      const params = { demo: demoMode, from: dateFrom || undefined, to: dateTo || undefined };
      const [summary, orderResponse, productResponse, categoryResponse, profileResponse, unknownProfileResponse] = await Promise.all([
        api.get('/dashboard/overview', { params }),
        api.get('/orders', { params: { demo: demoMode } }),
        api.get('/products', { params: { demo: demoMode } }),
        api.get('/categories'),
        api.get('/customer-profiles', { params: { demo: demoMode } }),
        api.get('/customer-profiles', { params: { provenance: 'UNKNOWN' } })
      ]);
      if (requestId !== refreshRequestId.current) return false;
      setOverview(summary.data);
      setOrders(Array.isArray(orderResponse.data) ? orderResponse.data : []);
      setProducts(Array.isArray(productResponse.data) ? productResponse.data : []);
      setCustomers(Array.isArray(profileResponse.data) ? profileResponse.data : []);
      setUnknownCustomers(Array.isArray(unknownProfileResponse.data) ? unknownProfileResponse.data : []);
      setCategories(Array.isArray(categoryResponse.data) ? categoryResponse.data : []);
      setCustomerLoadState({ mode: demoMode, status: 'ready' });
      return true;
    } catch (error) {
      if (requestId !== refreshRequestId.current) return false;
      setCustomerLoadState({ mode: demoMode, status: 'error' });
      if (!silent) setWorkspaceError(error.response?.data?.message || 'Could not load workspace data');
      if (error.response?.status === 401) logout();
      else if (!silent) notify(error.response?.data?.message || 'Could not load workspace data');
      return false;
    } finally {
      if (requestId === refreshRequestId.current) setLoading(false);
    }
  }, [demoMode, dateFrom, dateTo, logout, notify]);

  useEffect(() => {
    setOverview(null);
    setOrders([]);
    setProducts([]);
    setCustomers([]);
    setUnknownCustomers([]);
    setWorkspaceError('');
    setCustomerLoadState({ mode: demoMode, status: 'loading' });
  }, [demoMode]);

  useEffect(() => {
    const handleUnauthorized = () => logout();
    window.addEventListener('qc:unauthorized', handleUnauthorized);
    return () => window.removeEventListener('qc:unauthorized', handleUnauthorized);
  }, [logout]);

  useEffect(() => {
    if (!token) {
      setAuthReady(true);
      return undefined;
    }
    let active = true;
    setAuthReady(false);
    api.get('/auth/me')
      .then(response => {
        if (active) {
          setUser(response.data);
          setProfileName(response.data.name);
        }
      })
      .catch(() => {
        if (active) logout();
      })
      .finally(() => {
        if (active) setAuthReady(true);
      });
    return () => { active = false; };
  }, [token, logout]);

  useEffect(() => {
    if (!token || !authReady || !user) return undefined;
    refresh();
    const timer = window.setInterval(() => refresh(true), 30000);
    return () => window.clearInterval(timer);
  }, [token, authReady, user, refresh]);

  useEffect(() => {
    if (!token || !authReady || !user) return undefined;
    const controller = new AbortController();
    connectLiveEvents({
      signal: controller.signal,
      onConnected: () => setLive(true),
      onOrderCreated: () => {
        refresh(true);
        setNotifications(current => [{
          id: Date.now(), text: 'A new order was recorded', time: new Date().toISOString()
        }, ...current]);
        notify('New order received');
      }
    }).catch(() => {
      if (!controller.signal.aborted) setLive(false);
    });
    return () => controller.abort();
  }, [token, authReady, user, refresh, notify]);

  async function authenticate(event) {
    event.preventDefault();
    setBusy(true);
    setAuthError('');
    const values = new FormData(event.currentTarget);
    const payload = authMode === 'login'
      ? { email: values.get('email'), password: values.get('password') }
      : { name: values.get('name'), email: values.get('email'), password: values.get('password') };
    try {
      const response = await api.post(`/auth/${authMode}`, payload);
      localStorage.setItem('qc_token', response.data.token);
      setToken(response.data.token);
      setUser(response.data.user);
      setProfileName(response.data.user.name);
      setAuthReady(true);
    } catch (error) {
      setAuthError(error.response?.data?.message || 'Unable to connect. Check that the backend is running.');
    } finally {
      setBusy(false);
    }
  }

  async function createOrder(event) {
    event.preventDefault();
    try {
      await api.post('/orders', { ...orderForm, amount: Number(orderForm.amount) });
      setModal('');
      setOrderForm({
        customerName: '', category: categories[0]?.name || '', amount: '', status: 'COMPLETED',
        orderDate: localToday()
      });
      await refresh(true);
      notify('Order created successfully');
    } catch (error) {
      notify(error.response?.data?.message || 'Order could not be created');
    }
  }

  async function saveCustomer(event) {
    event.preventDefault();
    try {
      if (customerEditing) await api.put(`/customer-profiles/${customerEditing.id}`, customerForm);
      else await api.post('/customer-profiles', customerForm);
      setModal('');
      setCustomerEditing(null);
      setCustomerForm({ name: '', email: '', address: '' });
      await refresh(true);
      notify(customerEditing ? 'Customer updated' : 'Customer added');
    } catch (error) {
      notify(error.response?.data?.message || 'Customer could not be saved');
    }
  }

  async function confirmCustomerAsReal(customer) {
    if (!window.confirm(`Confirm ${customer.name} as a real customer profile?`)) return;
    try {
      await api.post(`/customer-profiles/${customer.id}/confirm-real`);
      const refreshed = await refresh(true);
      if (!refreshed) {
        notify('Customer was confirmed, but the list could not be refreshed');
        return;
      }
      notify('Customer provenance confirmed as real');
    } catch (error) {
      notify(error.response?.data?.message || 'Customer provenance could not be updated');
    }
  }

  async function deleteCustomer(customer) {
    if (customer.orders > 0) {
      notify('Customers with order history cannot be deleted');
      return;
    }
    if (!window.confirm(`Delete ${customer.name}?`)) return;
    try {
      await api.delete(`/customer-profiles/${customer.id}`);
      await refresh(true);
      notify('Customer deleted');
    } catch (error) {
      notify(error.response?.data?.message || 'Customer could not be deleted');
    }
  }

  async function updateOrderStatus(order, status) {
    if (order.demoData) {
      notify('Demo order statuses cannot be changed');
      return;
    }
    try {
      await api.put(`/orders/${order.id}/status`, { status });
      await refresh(true);
      notify(`Order status changed to ${status}`);
    } catch (error) {
      notify(error.response?.data?.message || 'Order status could not be updated');
    }
  }

  async function saveProduct(event) {
    event.preventDefault();
    try {
      const payload = { ...productForm, price: Number(productForm.price), stock: Number(productForm.stock) };
      if (editing) await api.put(`/products/${editing.id}`, payload);
      else await api.post('/products', payload);
      setModal('');
      setEditing(null);
      setProductForm({ name: '', sku: '', category: categories[0]?.name || '', price: '', stock: '' });
      await refresh(true);
      notify(editing ? 'Product updated' : 'Product added');
    } catch (error) {
      notify(error.response?.data?.message || 'Product could not be saved');
    }
  }

  async function deleteProduct(product) {
    if (!window.confirm(`Delete ${product.name}?`)) return;
    try {
      await api.delete(`/products/${product.id}`);
      await refresh(true);
      notify('Product deleted');
    } catch (error) {
      notify(error.response?.data?.message || 'Delete failed');
    }
  }

  async function saveCategory(event) {
    event.preventDefault();
    try {
      if (categoryEditing) await api.put(`/categories/${categoryEditing.id}`, categoryForm);
      else await api.post('/categories', categoryForm);
      const wasEditing = Boolean(categoryEditing);
      setModal('');
      setCategoryEditing(null);
      setCategoryForm({ name: '' });
      await refresh(true);
      notify(wasEditing ? 'Category updated' : 'Category added');
    } catch (error) {
      notify(error.response?.data?.message || 'Category could not be saved');
    }
  }

  async function deleteCategory(category) {
    if (category.productCount || category.orderCount) {
      notify('Reassign or remove the linked products and orders before deleting this category');
      return;
    }
    if (!window.confirm(`Delete category "${category.name}"?`)) return;
    try {
      await api.delete(`/categories/${category.id}`);
      await refresh(true);
      notify('Category deleted');
    } catch (error) {
      notify(error.response?.data?.message || 'Category could not be deleted');
    }
  }

  async function recoverCategories(useStarterCategories = false) {
    setCategoryRecoveryBusy(true);
    try {
      const response = await api.post('/categories/recover', { useStarterCategories });
      setStarterCategoriesAvailable(Boolean(response.data.starterCategoriesAvailable));
      const refreshed = await refresh(true);
      if (!refreshed) {
        notify('Categories were recovered, but the list could not be refreshed');
        return;
      }
      if (response.data.starterCategoriesAdded) {
        notify('Starter categories added to this account');
      } else if (response.data.recoveredCount > 0) {
        notify(`${response.data.recoveredCount} categories recovered from this account's records`);
      } else if (response.data.starterCategoriesAvailable) {
        notify('No categories were found in this account’s products or orders. Starter categories are available.');
      } else {
        notify('All categories are already available');
      }
    } catch (error) {
      notify(error.response?.data?.message || 'Categories could not be recovered');
    } finally {
      setCategoryRecoveryBusy(false);
    }
  }

  async function loadDemo() {
    try {
      const response = await api.post('/demo-data');
      if (demoMode) await refresh();
      else changeDataMode(true);
      notify(response.data.alreadyLoaded ? 'Demo data is ready' : 'Demo data added — separate from real sales');
    } catch (error) {
      notify(error.response?.data?.message || 'Demo data could not be loaded');
    }
  }

  async function resetDemo() {
    if (!window.confirm('Reset only this account’s demo data? Real orders and products will not be changed.')) return;
    try {
      await api.delete('/demo-data');
      if (demoMode) changeDataMode(false);
      else await refresh(true);
      notify('Demo data reset');
    } catch (error) {
      notify(error.response?.data?.message || 'Demo data could not be reset');
    }
  }

  async function saveProfile(event) {
    event.preventDefault();
    try {
      const response = await api.put('/auth/profile', { name: profileName });
      setUser(response.data);
      setProfileName(response.data.name);
      notify('Profile updated');
    } catch (error) {
      notify(error.response?.data?.message || 'Profile could not be updated');
    }
  }

  async function changePassword(event) {
    event.preventDefault();
    try {
      await api.post('/auth/password', { currentPassword, newPassword });
      setCurrentPassword('');
      setNewPassword('');
      notify('Password changed successfully');
    } catch (error) {
      notify(error.response?.data?.message || 'Password could not be changed');
    }
  }

  async function openOrderDetails(order) {
    setReturnPage(page);
    setRequestedOrder(order);
    setSelectedOrder(null);
    setOrderDetailError('');
    setOrderDetailState('loading');
    try {
      const response = await api.get(`/orders/${order.id}`, {
        params: { demo: Boolean(order.demoData) }
      });
      setSelectedOrder(response.data);
      setOrderDetailState('ready');
    } catch (error) {
      setOrderDetailError(error.response?.data?.message || 'Could not load this order. Check your connection and try again.');
      setOrderDetailState(error.response?.status === 404 ? 'not-found' : 'error');
    }
  }

  function closeOrderDetails() {
    setSelectedOrder(null);
    setRequestedOrder(null);
    setOrderDetailState('idle');
    setOrderDetailError('');
  }

  const categoryData = overview?.categoryRevenue || [];
  const dailyData = overview?.dailyRevenue || [];
  const totalOrders = Number(overview?.totalOrders || 0);
  const totalRevenue = Number(overview?.totalRevenue || 0);
  const averageOrder = Number(overview?.averageOrderValue || 0);
  const filteredOrders = orders.filter(order =>
    (statusFilter === 'All' || order.status === statusFilter)
    && `${order.id} ${order.customerName} ${order.category}`.toLowerCase().includes(search.toLowerCase())
  );
  const pageSize = 10;
  const pageOrders = filteredOrders.slice(orderPage * pageSize, (orderPage + 1) * pageSize);
  const hasDemoData = Boolean(overview?.hasDemoData);
  const customersReady = customerLoadState.mode === demoMode && customerLoadState.status === 'ready';
  const isAdmin = user?.role === 'ADMIN';

  function exportCsv(rows, filename) {
    if (!rows.length) {
      notify('No data to export');
      return;
    }
    const keys = Object.keys(rows[0]);
    const csv = [keys.join(','), ...rows.map(row =>
      keys.map(key => `"${String(row[key] ?? '').replaceAll('"', '""')}"`).join(',')
    )].join('\n');
    const url = URL.createObjectURL(new Blob([csv], { type: 'text/csv' }));
    const anchor = document.createElement('a');
    anchor.href = url;
    anchor.download = filename;
    anchor.click();
    URL.revokeObjectURL(url);
  }

  function openPage(nextPage) {
    setPage(nextPage);
    setMobileNav(false);
  }

  function openImport(type) {
    setImportType(type);
    setImportFile(null);
    setImportPreview(null);
    setImportError('');
    setModal('import');
  }

  function downloadBlob(blob, filename) {
    const url = URL.createObjectURL(blob);
    const anchor = document.createElement('a');
    anchor.href = url;
    anchor.download = filename;
    anchor.click();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  }

  async function downloadImportTemplate() {
    try {
      const response = await api.get(`/imports/templates/${importType}`, { responseType: 'blob' });
      downloadBlob(response.data, `quickcart-${importType}-template.csv`);
    } catch (error) {
      notify(error.response?.data?.message || 'CSV template could not be downloaded');
    }
  }

  async function previewImport(event) {
    event.preventDefault();
    if (!importFile) {
      setImportError('Choose a CSV file to preview');
      return;
    }
    setImportBusy(true);
    setImportError('');
    try {
      const body = new FormData();
      body.append('file', importFile);
      const response = await api.post(`/imports/${importType}/preview`, body, { timeout: 120000 });
      setImportPreview(response.data);
    } catch (error) {
      setImportPreview(null);
      setImportError(error.response?.data?.message || 'CSV could not be validated');
    } finally {
      setImportBusy(false);
    }
  }

  async function commitImport(event) {
    event.preventDefault();
    if (!importFile || !importPreview?.canImport) return;
    setImportBusy(true);
    setImportError('');
    try {
      const body = new FormData();
      body.append('file', importFile);
      const response = await api.post(`/imports/${importType}`, body, { timeout: 120000 });
      setModal('');
      setImportFile(null);
      setImportPreview(null);
      if (demoMode) changeDataMode(false);
      else {
        const refreshed = await refresh(true);
        if (!refreshed) {
          notify(`${response.data.importedCount} ${importType} imported, but the workspace could not be refreshed`);
          return;
        }
      }
      notify(`${response.data.importedCount} ${importType} imported successfully`);
    } catch (error) {
      if (error.response?.status === 422 && error.response.data?.rows) {
        setImportPreview(error.response.data);
        setImportError('The CSV or account data changed after preview. Review the updated validation results.');
      } else {
        setImportError(error.response?.data?.message || 'Import could not be completed');
      }
    } finally {
      setImportBusy(false);
    }
  }

  function downloadImportErrors() {
    if (!importPreview) return;
    const invalidRows = importPreview.rows.filter(row => row.errors.length > 0);
    const valueHeaders = [...new Set(invalidRows.flatMap(row => Object.keys(row.values)))];
    const headers = [...valueHeaders, 'errors'];
    const cell = value => {
      let text = String(value ?? '');
      if (/^[\t\r ]*[=+\-@]/.test(text)) text = `'${text}`;
      return `"${text.replaceAll('"', '""')}"`;
    };
    const csv = [
      ['line', ...headers].map(cell).join(','),
      ...invalidRows.map(row => [
        row.line,
        ...valueHeaders.map(key => row.values[key] || ''),
        row.errors.join('; ')
      ].map(cell).join(','))
    ].join('\r\n');
    downloadBlob(new Blob([csv], { type: 'text/csv;charset=utf-8' }),
      `quickcart-${importType}-import-errors.csv`);
  }

  if (token && !authReady) return <div className="loading-state"><span className="spinner" /> Verifying your session…</div>;
  if (!token) {
    return <AuthPage
      mode={authMode}
      setMode={setAuthMode}
      onSubmit={authenticate}
      busy={busy}
      error={authError}
      showPassword={showPassword}
      setShowPassword={setShowPassword}
    />;
  }

  return (
    <div className={`app-shell ${collapsed ? 'sidebar-collapsed' : ''}`}>
      {mobileNav && <div className="mobile-scrim" onClick={() => setMobileNav(false)} />}
      <aside className={`sidebar ${mobileNav ? 'mobile-open' : ''}`}>
        <div className="sidebar-top">
          <div className="brand">
            <span className="brand-mark"><ShoppingBag size={18} /></span>
            {!collapsed && <span>quickcart<span className="brand-sub"> intelligence</span></span>}
          </div>
          <button className="collapse-btn" onClick={() => setCollapsed(value => !value)} title="Collapse sidebar" aria-label="Collapse sidebar">
            <ChevronLeft size={17} />
          </button>
        </div>
        <div className="workspace-switch">
          <div className="workspace-icon">Q</div>
          {!collapsed && <div><strong>QuickCart Store</strong><small>Business workspace</small></div>}
          {!collapsed && <ChevronDown size={15} />}
        </div>
        <nav className="sidebar-nav" aria-label="Main navigation">
          {navGroups.map(group => (
            <div className="nav-group" key={group.label}>
              <div className="nav-label">{collapsed ? '···' : group.label}</div>
              {group.items.map(([name, Icon]) => (
                <button
                  key={name}
                  className={`nav-item ${page === name ? 'selected' : ''}`}
                  onClick={() => openPage(name)}
                  title={collapsed ? name : undefined}
                  aria-current={page === name ? 'page' : undefined}
                >
                  <Icon size={18} />
                  {!collapsed && <span>{name}</span>}
                  {!collapsed && name === 'Orders' && <span className="nav-count">{orders.length}</span>}
                </button>
              ))}
            </div>
          ))}
        </nav>
        <div className="sidebar-bottom">
          <div className="live-card">
            <div className="live-icon"><Activity size={17} /></div>
            {!collapsed && <div><strong>Live analytics</strong><small><i className={live ? 'dot-on' : 'dot-off'} /> {live ? 'Connected' : 'Auto-refreshing'}</small></div>}
          </div>
          <div className="profile-row">
            <div className="avatar">{(user?.name || 'Q').slice(0, 1).toUpperCase()}</div>
            {!collapsed && <button className="profile-meta" onClick={() => openPage('Account')} title="Open account profile"><strong>{user?.name}</strong><small>{user?.email}</small></button>}
            <button className="icon-button logout-btn" onClick={logout} title="Sign out" aria-label="Sign out"><LogOut size={17} /></button>
          </div>
        </div>
      </aside>

      <main className="main-area">
        <header className="topbar">
          <div className="topbar-left">
            <button className="mobile-menu icon-button" onClick={() => setMobileNav(true)} aria-label="Open navigation"><Menu size={20} /></button>
            <div className="crumb">Workspace <ChevronRight size={13} /> <strong>{page}</strong></div>
          </div>
          <div className="topbar-right">
            <div className="global-search"><Search size={16} /><input value={search} onChange={event => { setSearch(event.target.value); setOrderPage(0); }} placeholder="Search this workspace…" /><kbd>⌘ K</kbd></div>
            <button className="icon-button notification-btn" onClick={() => openPage('Notifications')} title="Notifications" aria-label="Notifications"><Bell size={18} />{notifications.length > 0 && <i />}</button>
            <button className="top-avatar" onClick={() => openPage('Account')} title="Open account">{(user?.name || 'Q').slice(0, 1).toUpperCase()}</button>
          </div>
        </header>

        <div className="page-wrap">
          <div className="page-heading">
            <div>
              <div className="eyebrow">{page === 'Overview' && totalOrders === 0 && !demoMode ? 'WELCOME TO QUICKCART INTELLIGENCE' : 'YOUR BUSINESS AT A GLANCE'}</div>
              <h1>{page}</h1>
              <p>{pageDescription(page, totalOrders === 0 && products.length === 0 && !demoMode)}</p>
            </div>
            <div className="heading-actions">
              <span className={`connection-pill ${live ? 'online' : ''}`}><i /> {live ? 'Live connection' : 'Auto-refreshing'}</span>
              <button className="button secondary" onClick={() => refresh()}><RefreshCw size={15} /> Refresh</button>
              <div className="mode-switch" role="group" aria-label="Select data mode">
                <button type="button" className={!demoMode ? 'active' : ''} aria-pressed={!demoMode}
                  onClick={() => changeDataMode(false)}>Real Data</button>
                <button type="button" className={demoMode ? 'active' : ''} aria-pressed={demoMode}
                  onClick={() => changeDataMode(true)}>Demo Data</button>
              </div>
              {demoMode && <span className="demo-label">DEMO DATA</span>}
              {demoMode && !hasDemoData && <button className="button secondary" onClick={loadDemo}><Sparkles size={15} /> Load demo data</button>}
              {['Overview', 'Orders'].includes(page) && !demoMode && (categories.length
                ? <button className="button primary" onClick={() => { setOrderForm({ customerName: '', category: categories[0].name, amount: '', status: 'COMPLETED', orderDate: localToday() }); setModal('order'); }}><Plus size={16} /> Add order</button>
                : <button className="button secondary" onClick={() => setPage('Categories')}><Tag size={15} /> Recover categories</button>)}
              {page === 'Products' && !demoMode && (categories.length
                ? <button className="button primary" onClick={() => { setEditing(null); setProductForm({ name: '', sku: '', category: categories[0].name, price: '', stock: '' }); setModal('product'); }}><Plus size={16} /> Add product</button>
                : <button className="button secondary" onClick={() => setPage('Categories')}><Tag size={15} /> Recover categories</button>)}
            </div>
          </div>

          {page !== 'Customers' && loading && !overview ? <div className="loading-state" role="status"><span className="spinner" /> Loading your workspace…</div>
            : page !== 'Customers' && workspaceError && !overview ? <div className="loading-state" role="alert">
              <p>{workspaceError}</p><button className="button secondary" onClick={() => refresh()}><RefreshCw size={15} /> Retry</button>
            </div> : (
            <>
              {page === 'Overview' && (
                <>
                  {totalOrders === 0 && products.length === 0 && (!demoMode || !overview?.hasDemoData) && (
                    <section className="onboarding panel">
                      <div className="onboarding-icon"><Sparkles size={20} /></div>
                      <div className="onboarding-copy">
                        <h2>Welcome to QuickCart Intelligence</h2>
                        <p>Your analytics dashboard is ready. Start by adding your first order or importing your sales data.</p>
                        <small>Import product, category and order CSV files from Reports. Imported records are kept separate from demo data.</small>
                      </div>
                      <div className="onboarding-actions">
                        <button className="button primary" onClick={() => categories.length
                          ? (setOrderForm({ customerName: '', category: categories[0].name, amount: '', status: 'COMPLETED', orderDate: localToday() }), setModal('order'))
                          : setPage('Categories')}>
                          {categories.length ? <><Plus size={15} /> Create first order</> : <><Tag size={15} /> Recover categories</>}
                        </button>
                        <button className="button secondary" onClick={() => {
                          setPage(categories.length ? 'Products' : 'Categories');
                          if (categories.length) {
                            setProductForm({ name: '', sku: '', category: categories[0].name, price: '', stock: '' });
                            setModal('product');
                          }
                        }}>
                          {categories.length ? <><Package size={15} /> Add product</> : <><Tag size={15} /> Recover categories</>}
                        </button>
                        <button className="button secondary" onClick={() => setPage('Reports')}><Upload size={15} /> Import CSV</button>
                        <button className="text-button" onClick={loadDemo}>Load demo data <ChevronRight size={14} /></button>
                      </div>
                    </section>
                  )}
                  <div className="overview-filters">
                    <label>From <input type="date" value={dateFrom} max={dateTo || undefined} onChange={event => setDateFrom(event.target.value)} /></label>
                    <label>To <input type="date" value={dateTo} min={dateFrom || undefined} onChange={event => setDateTo(event.target.value)} /></label>
                    {(dateFrom || dateTo) && <button className="text-button" onClick={() => { setDateFrom(''); setDateTo(''); }}>Clear dates</button>}
                    <span>{demoMode ? 'DEMO DATA — NOT REAL SALES' : 'REAL BUSINESS DATA'}</span>
                  </div>
                  <div className="welcome-line">
                    <div><h2>Good to see you, {user?.name?.split(' ')[0] || 'there'} <span>✦</span></h2><p>Here’s what’s happening with your store.</p></div>
                    <div className="date-chip"><CalendarDays size={15} />{new Date().toLocaleDateString('en-IN', { weekday: 'short', day: '2-digit', month: 'short', year: 'numeric' })}</div>
                  </div>
                  <div className="metric-grid">
                    <Metric icon={TrendingUp} label="Total revenue" value={money(totalRevenue)} hint={demoMode ? 'Demo sales only' : 'Real recorded orders'} tint="violet" />
                    <Metric icon={ShoppingBag} label="Total orders" value={totalOrders.toLocaleString('en-IN')} hint={demoMode ? 'Demo orders only' : 'Real recorded orders'} tint="blue" />
                    <Metric icon={Users} label="Customer profiles" value={Number(overview?.totalCustomerProfiles || 0).toLocaleString('en-IN')} hint="Selected source · account-wide" tint="teal" />
                    <Metric icon={Users} label="Unique buyers" value={Number(overview?.uniqueBuyers ?? overview?.totalCustomers ?? 0).toLocaleString('en-IN')} hint="Selected source and date range" tint="teal" />
                    <Metric icon={Package} label="Products" value={products.length.toLocaleString('en-IN')} hint={demoMode ? 'Demo catalogue' : 'Your catalogue'} tint="orange" />
                    <Metric icon={Tag} label="Categories" value={Number(overview?.totalCategories || 0).toLocaleString('en-IN')} hint="Account-wide categories" tint="blue" />
                    <Metric icon={Activity} label="Average order value" value={money(averageOrder)} hint="Revenue-eligible orders" tint="violet" />
                  </div>
                  <div className="chart-grid">
                    <section className="panel revenue-panel">
                      <div className="panel-head"><div><h3>Revenue overview</h3><p>Saved orders by day · date filters apply to this view</p></div><select value={period} onChange={event => setPeriod(event.target.value)}><option>7 days</option><option>30 days</option><option>All time</option></select></div>
                      <div className="chart-area">
                        {dailyData.length ? <Suspense fallback={<div className="chart-loading" role="status">Loading chart…</div>}><AnalyticsCharts kind="revenue" data={dateFrom || dateTo ? dailyData : filterDaily(dailyData, period)} money={money} dateFmt={dateFmt} /></Suspense> : <Empty icon={BarChart3} title="No revenue data yet" text="Create your first order or explore clearly labelled demo data." />}
                      </div>
                    </section>
                    <section className="panel category-panel">
                      <PanelTitle title="Revenue by category" desc="Category contribution" action={<button className="text-button" onClick={() => setPage('Categories')}>View all <ChevronRight size={14} /></button>} />
                      {categoryData.length ? <Suspense fallback={<div className="chart-loading donut-loading" role="status">Loading chart…</div>}><AnalyticsCharts kind="categories" data={categoryData} money={money} /></Suspense> : <Empty icon={Tag} title="No category activity" text="Category analytics appear when orders are recorded." />}
                    </section>
                  </div>
                  <section className="panel table-panel"><PanelTitle title="Recent orders" desc="Latest activity in this data view" action={<button className="text-button" onClick={() => setPage('Orders')}>View all orders <ChevronRight size={14} /></button>} /><OrderTable rows={orders.slice(0, 6)} onOrderClick={openOrderDetails} /></section>
                </>
              )}

              {page === 'Orders' && (
                <section className="panel full-panel">
                  <div className="toolbar">
                    <div className="filter-search"><Search size={16} /><input value={search} onChange={event => { setSearch(event.target.value); setOrderPage(0); }} placeholder="Search order, customer or category" /></div>
                    <select value={statusFilter} onChange={event => { setStatusFilter(event.target.value); setOrderPage(0); }}><option>All</option><option>COMPLETED</option><option>PENDING</option><option>CANCELLED</option></select>
                    <button className="button secondary" onClick={() => exportCsv(filteredOrders, 'quickcart-orders.csv')}><Download size={15} /> Export CSV</button>
                  </div>
                  {demoMode && <p className="demo-notice">Demo orders are sample records and are not real customer sales.</p>}
                  {filteredOrders.length ? <OrderTable rows={pageOrders} onOrderClick={openOrderDetails} /> : (
                    <Empty
                      icon={ShoppingBag}
                      title={orders.length ? 'No matching orders' : demoMode ? 'No demo orders' : 'No orders yet'}
                      text={orders.length
                        ? 'Try another search or status filter.'
                        : demoMode ? 'Demo orders are optional and separate from real business records.'
                          : 'Create an order to begin tracking real sales.'}
                      action={orders.length ? null : demoMode && !hasDemoData
                        ? <button className="button secondary" onClick={loadDemo}><Sparkles size={15} /> Load demo data</button>
                        : !demoMode && categories.length
                          ? <button className="button primary" onClick={() => { setOrderForm({ customerName: '', category: categories[0].name, amount: '', status: 'COMPLETED', orderDate: localToday() }); setModal('order'); }}><Plus size={15} /> Add order</button>
                          : !demoMode
                            ? <button className="button secondary" onClick={() => setPage('Categories')}><Tag size={15} /> Recover categories first</button>
                            : null}
                    />
                  )}
                  {filteredOrders.length > pageSize && <div className="pagination"><span>Showing {orderPage * pageSize + 1}–{Math.min((orderPage + 1) * pageSize, filteredOrders.length)} of {filteredOrders.length}</span><button className="button secondary" disabled={orderPage === 0} onClick={() => setOrderPage(value => value - 1)}>Previous</button><button className="button secondary" disabled={(orderPage + 1) * pageSize >= filteredOrders.length} onClick={() => setOrderPage(value => value + 1)}>Next</button></div>}
                </section>
              )}

              {page === 'Products' && (
                <section className="panel full-panel">
                  <div className="toolbar"><div className="filter-search"><Search size={16} /><input value={search} onChange={event => setSearch(event.target.value)} placeholder="Search products" /></div><button className="button secondary" onClick={() => exportCsv(products, 'quickcart-products.csv')}><Download size={15} /> Export CSV</button></div>
                  {demoMode && <p className="demo-notice">Demo catalogue items are sample records.</p>}
                  {products.length ? <div className="table-scroll"><table><thead><tr><th>PRODUCT</th><th>SKU</th><th>CATEGORY</th><th>PRICE</th><th>STOCK</th><th>STATUS</th><th /></tr></thead><tbody>
                    {products.filter(product => `${product.name} ${product.sku || ''} ${product.category}`.toLowerCase().includes(search.toLowerCase())).map(product => (
                      <tr key={product.id}><td><div className="product-cell"><div className="product-thumb"><Package size={17} /></div><strong>{product.name}</strong>{product.demoData && <span className="demo-label">DEMO</span>}</div></td><td>{product.sku || '—'}</td><td>{product.category}</td><td className="amount">{money(product.price)}</td><td>{product.stock}</td><td><span className={`status-badge ${Number(product.stock) > 5 ? 'good' : 'warning'}`}>{Number(product.stock) > 5 ? 'In stock' : 'Low stock'}</span></td><td>{product.demoData ? <span className="demo-readonly">Sample</span> : <div className="row-actions"><button className="icon-button" onClick={() => { setEditing(product); setProductForm({ name: product.name, sku: product.sku || '', category: product.category, price: product.price, stock: product.stock }); setModal('product'); }} title="Edit product" aria-label="Edit product"><Pencil size={15} /></button><button className="icon-button danger-icon" onClick={() => deleteProduct(product)} title="Delete product" aria-label="Delete product"><Trash2 size={15} /></button></div>}</td></tr>
                    ))}
                  </tbody></table></div> : <Empty icon={Package} title="Your catalogue is ready" text="Add a product to start managing inventory." action={<button className="button primary" onClick={() => {
                    if (!categories.length) setPage('Categories');
                    else { setProductForm({ name: '', sku: '', category: categories[0].name, price: '', stock: '' }); setModal('product'); }
                  }}>{categories.length ? <><Plus size={15} /> Add product</> : <><Tag size={15} /> Recover categories</>}</button>} />}
                </section>
              )}

              {page === 'Customers' && (
                <section className="panel full-panel">
                  <div className="toolbar">
                    <div className="filter-search"><Search size={16} /><input value={search} onChange={event => setSearch(event.target.value)} placeholder="Search customers" /></div>
                    <button className="button secondary" disabled={!customersReady} onClick={() => exportCsv(customers, 'quickcart-customers.csv')}><Download size={15} /> Export CSV</button>
                    {!demoMode && <button className="button primary" onClick={() => { setCustomerEditing(null); setCustomerForm({ name: '', email: '', address: '' }); setModal('customer'); }}><Plus size={15} /> Add customer</button>}
                  </div>
                  {!customersReady ? customerLoadState.mode === demoMode && customerLoadState.status === 'error' ? (
                    <div className="loading-state" role="alert">
                      <p>Could not load customers for the selected data source.</p>
                      <button className="button secondary" onClick={() => refresh()}><RefreshCw size={15} /> Retry</button>
                    </div>
                  ) : (
                    <div className="loading-state" role="status"><span className="spinner" /> Loading customers…</div>
                  ) : customers.length ? (
                    <CustomerTable
                      customers={customers.filter(customer => customer.name.toLowerCase().includes(search.toLowerCase()))}
                      canManage={!demoMode}
                      onEdit={customer => { setCustomerEditing(customer); setCustomerForm({ name: customer.name || '', email: customer.email || '', address: customer.address || '' }); setModal('customer'); }}
                      onDelete={deleteCustomer}
                    />
                  ) : (
                    <Empty
                      icon={Users}
                      title={demoMode ? 'No demo customers' : 'No customers yet'}
                      text={demoMode ? 'Demo customer profiles appear when demo data is loaded.' : 'Add a customer or record an order to create a customer profile.'}
                      action={!demoMode && <button className="button primary" onClick={() => { setCustomerEditing(null); setCustomerForm({ name: '', email: '', address: '' }); setModal('customer'); }}><Plus size={15} /> Add customer</button>}
                    />
                  )}
                  {!demoMode && unknownCustomers.length > 0 && (
                    <section className="customer-provenance-review" aria-label="Customers needing provenance review">
                      <PanelTitle title="Needs provenance review"
                        desc="Legacy profiles excluded from Real and Demo views until you confirm their source." />
                      <UnknownCustomerTable customers={unknownCustomers} onConfirm={confirmCustomerAsReal} />
                    </section>
                  )}
                </section>
              )}

              {page === 'Analytics' && <><div className="metric-grid three"><Metric icon={TrendingUp} label="Revenue" value={money(totalRevenue)} hint="Selected data view" tint="violet" /><Metric icon={ShoppingBag} label="Orders" value={totalOrders} hint="Selected data view" tint="blue" /><Metric icon={Activity} label="Average order value" value={money(averageOrder)} hint="Revenue divided by orders" tint="teal" /></div><div className="chart-grid"><section className="panel"><PanelTitle title="Sales trend" desc="Revenue by recorded date" /><div className="chart-area tall">{dailyData.length ? <Suspense fallback={<div className="chart-loading" role="status">Loading chart…</div>}><AnalyticsCharts kind="sales" data={dailyData} money={money} /></Suspense> : <Empty icon={BarChart3} title="Not enough data" text="Revenue charts appear after an order is recorded." />}</div></section><section className="panel"><PanelTitle title="Category performance" desc="Revenue grouped by category" /><CategoryBreakdown categories={categoryData} totalRevenue={totalRevenue} /></section></div></>}

              {page === 'Categories' && (
                <div className="category-management">
                  <section className="panel full-panel">
                    <PanelTitle
                      title="Category management"
                      desc="Organize the categories used by your products and orders."
                      action={isAdmin && <button className="button primary" onClick={() => { setCategoryEditing(null); setCategoryForm({ name: '' }); setModal('category'); }}><Plus size={15} /> Add category</button>}
                    />
                    {categories.length ? (
                      <div className="table-scroll category-table-wrap">
                        <table>
                          <thead><tr><th>CATEGORY</th><th>PRODUCTS</th><th>ORDERS</th><th /></tr></thead>
                          <tbody>
                            {categories.filter(category => category.name.toLowerCase().includes(search.toLowerCase())).map(category => (
                              <tr key={category.id}>
                                <td><div className="category-name-cell"><span className="category-icon"><Tag size={16} /></span><strong>{category.name}</strong></div></td>
                                <td>{category.productCount}</td>
                                <td>{category.orderCount}</td>
                                <td>{isAdmin && <div className="row-actions">
                                  <button className="icon-button" onClick={() => { setCategoryEditing(category); setCategoryForm({ name: category.name }); setModal('category'); }} title="Edit category" aria-label={`Edit ${category.name}`}><Pencil size={15} /></button>
                                  <button className="icon-button danger-icon" onClick={() => deleteCategory(category)} title="Delete category" aria-label={`Delete ${category.name}`}><Trash2 size={15} /></button>
                                </div>}</td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    ) : (
                      <Empty icon={Tag} title="No categories yet"
                        text="Recover names from this account’s existing products and orders. This does not change those records."
                        action={<div className="empty-actions">
                          <button className="button secondary" onClick={() => recoverCategories(false)} disabled={categoryRecoveryBusy}>
                            <RefreshCw size={15} /> {categoryRecoveryBusy ? 'Recovering…' : 'Recover from existing records'}
                          </button>
                          {starterCategoriesAvailable && <button className="button secondary" onClick={() => recoverCategories(true)} disabled={categoryRecoveryBusy}>
                            Add starter categories
                          </button>}
                          {isAdmin && <button className="button primary" onClick={() => { setCategoryEditing(null); setCategoryForm({ name: '' }); setModal('category'); }}><Plus size={15} /> Add category</button>}
                        </div>}
                      />
                    )}
                  </section>
                  <section className="panel full-panel">
                    <PanelTitle title="Revenue by category" desc="Revenue analytics for the selected data view." />
                    <div className="category-cards">
                      {categoryData.length ? categoryData.map((category, index) => (
                        <div className="category-card" key={category.category}>
                          <div className="category-icon" style={{ background: `${palette[index % palette.length]}18`, color: palette[index % palette.length] }}><Tag size={20} /></div>
                          <h3>{category.category}</h3>
                          <strong>{money(category.revenue)}</strong>
                          <small>{totalRevenue ? (Number(category.revenue) / totalRevenue * 100).toFixed(1) : 0}% of selected revenue</small>
                        </div>
                      )) : <Empty icon={Tag} title="No category activity" text="Revenue appears here when orders are recorded." />}
                    </div>
                  </section>
                </div>
              )}

              {page === 'Reports' && <>
                <section className="panel full-panel">
                  <PanelTitle title="Business reports" desc="Export data from the currently selected workspace view." />
                  <div className="report-grid">
                    <ReportCard icon={ShoppingBag} title="Orders report" desc="Order ID, customer, category, amount and status." onClick={() => exportCsv(orders, 'quickcart-orders-report.csv')} />
                    <ReportCard icon={Package} title="Product inventory" desc="Catalogue, SKU, price and stock levels." onClick={() => exportCsv(products, 'quickcart-inventory-report.csv')} />
                    <ReportCard icon={Users} title="Customer summary" desc="Order count, spend and latest order date." onClick={() => exportCsv(customers, 'quickcart-customer-report.csv')} />
                    <ReportCard icon={BarChart3} title="Category revenue" desc="Revenue grouped by order category." onClick={() => exportCsv(categoryData, 'quickcart-category-report.csv')} />
                  </div>
                </section>
                <section className="panel full-panel import-panel">
                  <PanelTitle title="Bulk import" desc="Preview and validate CSV files before importing account-owned records." />
                  <p className="import-note">Imports always create real records; demo data is unchanged. Each file is imported atomically—any validation error prevents all rows from being saved.</p>
                  <div className="report-grid">
                    <ImportCard icon={Package} title="Products" desc="Product name, optional SKU, category, price and stock." onClick={() => openImport('products')} />
                    {isAdmin
                      ? <ImportCard icon={Tag} title="Categories" desc="Create account-owned categories for products and orders." onClick={() => openImport('categories')} />
                      : <ImportCard icon={Tag} title="Categories" desc="Category imports require an administrator account." disabled />}
                    <ImportCard icon={Users} title="Customers" desc="Customer name with optional email and address. Profiles only; no orders are created." onClick={() => openImport('customers')} />
                    <ImportCard icon={ShoppingBag} title="Orders" desc="Customer name, existing category and order amount." onClick={() => openImport('orders')} />
                  </div>
                </section>
              </>}

              {(page === 'Account' || page === 'Settings') && (
                <section className="panel settings-panel">
                  <PanelTitle title={page === 'Account' ? 'Account profile' : 'Workspace settings'} desc="Your profile is loaded from the authenticated account." />
                  <form onSubmit={saveProfile} className="settings-form">
                    <div className="settings-section"><div className="settings-icon"><UserCircle size={19} /></div><div><h3>Profile information</h3><p>Update your account name.</p></div></div>
                    <div className="account-summary"><div className="account-avatar">{(user?.name || 'Q').slice(0, 1).toUpperCase()}</div><div><strong>{user?.name}</strong><span>{user?.email}</span></div></div>
                    <label>Full name<input value={profileName} onChange={event => setProfileName(event.target.value)} required minLength="2" maxLength="80" /></label>
                    <label>Email address<input value={user?.email || ''} disabled /></label>
                    {user?.createdAt && <div className="account-meta">Account created {dateFmt(user.createdAt)}</div>}
                    <button className="button primary">Save profile</button>
                  </form>
                  <div className="settings-divider" />
                  <form onSubmit={changePassword} className="settings-form password-form">
                    <div className="settings-section"><div className="settings-icon"><KeyRound size={19} /></div><div><h3>Change password</h3><p>Confirm your current password before choosing a new one.</p></div></div>
                    <label>Current password<input type="password" value={currentPassword} onChange={event => setCurrentPassword(event.target.value)} required autoComplete="current-password" /></label>
                    <label>New password<input type="password" value={newPassword} onChange={event => setNewPassword(event.target.value)} required minLength="8" maxLength="72" autoComplete="new-password" /></label>
                    <button className="button secondary">Update password</button>
                  </form>
                  <div className="settings-divider" />
                  {page === 'Settings' && hasDemoData && <div className="settings-section demo-settings"><div className="settings-icon"><Sparkles size={19} /></div><div><h3>Demo data</h3><p>Remove sample orders and products only. Real records are not affected.</p></div><button className="button secondary" onClick={resetDemo}>Reset demo data</button></div>}
                  {page === 'Settings' && hasDemoData && <div className="settings-divider" />}
                  <div className="settings-section"><div className="settings-icon"><LogOut size={19} /></div><div><h3>Sign out</h3><p>End your current session on this device.</p></div><button className="button secondary" onClick={logout}>Sign out</button></div>
                </section>
              )}

              {page === 'Notifications' && <section className="panel full-panel"><PanelTitle title="Notifications" desc="Recent order activity from your account." action={notifications.length > 0 && <button className="text-button" onClick={() => setNotifications([])}>Clear all</button>} />{notifications.length ? notifications.map(notification => <div className="notification-row" key={notification.id}><div className="notification-icon"><Bell size={17} /></div><div><strong>{notification.text}</strong><small>{new Date(notification.time).toLocaleString()}</small></div><CheckCircle2 size={16} className="notification-check" /></div>) : <Empty icon={Bell} title="You’re all caught up" text="New order activity appears here while your secure live connection is active." />}</section>}
            </>
          )}
          <footer className="footer"><span>© {new Date().getFullYear()} QuickCart Intelligence</span><span><i className={live ? 'dot-on' : 'dot-off'} /> {live ? 'Live updates connected' : 'Auto-refreshing every 30 seconds'}</span></footer>
        </div>
      </main>

      {modal && <div className="modal-backdrop" onMouseDown={event => { if (!importBusy && event.target === event.currentTarget) setModal(''); }}>
        <form className={`dialog ${modal === 'import' ? 'import-dialog' : ''}`} onSubmit={modal === 'import' ? (importPreview?.canImport ? commitImport : previewImport) : modal === 'order' ? createOrder : modal === 'category' ? saveCategory : modal === 'customer' ? saveCustomer : saveProduct}>
          <div className="dialog-head">
            <div><div className="eyebrow">{modal === 'import' ? 'SAFE CSV IMPORT' : 'WORKSPACE MANAGEMENT'}</div><h2>{modal === 'import' ? `Import ${importType}` : modal === 'order' ? 'Create new order' : modal === 'category' ? (categoryEditing ? 'Edit category' : 'Add a category') : modal === 'customer' ? (customerEditing ? 'Edit customer' : 'Add customer') : editing ? 'Edit product' : 'Add a product'}</h2></div>
            <button type="button" className="icon-button" onClick={() => setModal('')} disabled={modal === 'import' && importBusy} aria-label="Close dialog"><X size={19} /></button>
          </div>
          {modal === 'import' ? <>
            <p className="import-note">Download the template, fill in your records, then preview the CSV. Existing account categories are required for products and orders.</p>
            <button type="button" className="button secondary" onClick={downloadImportTemplate} disabled={importBusy}><Download size={15} /> Download {importType} template</button>
            <label>CSV file<input type="file" accept=".csv,text/csv" required disabled={importBusy} onChange={event => {
              setImportFile(event.target.files?.[0] || null);
              setImportPreview(null);
              setImportError('');
            }} /></label>
            {importError && <div className="form-error" role="alert"><AlertCircle size={16} />{importError}</div>}
            {importPreview && <div className="import-preview" role="status">
              <div className="import-summary"><strong>{importPreview.validRows} valid</strong><span>{importPreview.invalidRows} invalid</span><span>{importPreview.totalRows} total rows</span></div>
              {importPreview.errors.map(error => <p className="import-file-error" key={error}>{error}</p>)}
              {importPreview.invalidRows > 0 && <>
                <button type="button" className="text-button" onClick={downloadImportErrors}><Download size={14} /> Download error report</button>
                <div className="import-error-list">
                  {importPreview.rows.filter(row => row.errors.length > 0).slice(0, 20).map(row => (
                    <div className="import-error-row" key={row.line}><strong>Line {row.line}</strong><span>{row.errors.join('; ')}</span></div>
                  ))}
                  {importPreview.invalidRows > 20 && <small>Showing 20 of {importPreview.invalidRows} invalid rows. Download the report for all errors.</small>}
                </div>
              </>}
              {importPreview.canImport && <p className="import-ready">All rows are valid. Importing will save all {importPreview.validRows} records in one transaction.</p>}
            </div>}
          </> : modal === 'order' ? <>
            <label>Customer name<input list="real-customer-options" value={orderForm.customerName} onChange={event => setOrderForm({ ...orderForm, customerName: event.target.value })} placeholder="Select or enter a customer name" required minLength="2" maxLength="120" />
              <datalist id="real-customer-options">{customers.filter(customer => customer.provenance === 'REAL').map(customer => <option key={customer.id} value={customer.name} />)}</datalist>
            </label>
            <label>Category<select value={orderForm.category} onChange={event => setOrderForm({ ...orderForm, category: event.target.value })} required>
              <option value="" disabled>Select a category</option>{categories.map(category => <option key={category.id} value={category.name}>{category.name}</option>)}
            </select></label>
            <label>Order date<input type="date" value={orderForm.orderDate || localToday()} max={localToday()} onChange={event => setOrderForm({ ...orderForm, orderDate: event.target.value })} required /></label>
            <label>Order amount (₹)<input type="number" min="1" max="9999999999.99" step="0.01" value={orderForm.amount} onChange={event => setOrderForm({ ...orderForm, amount: event.target.value })} required /></label>
            <label>Order status<select value={orderForm.status} onChange={event => setOrderForm({ ...orderForm, status: event.target.value })}>
              <option>PENDING</option><option>PROCESSING</option><option>COMPLETED</option><option>CANCELLED</option><option>REFUNDED</option>
            </select></label>
          </> : modal === 'customer' ? <>
            <label>Customer name<input value={customerForm.name} onChange={event => setCustomerForm({ ...customerForm, name: event.target.value })} required minLength="2" maxLength="120" /></label>
            <label>Email address<input type="email" value={customerForm.email} onChange={event => setCustomerForm({ ...customerForm, email: event.target.value })} maxLength="254" /></label>
            <label>Address<textarea value={customerForm.address} onChange={event => setCustomerForm({ ...customerForm, address: event.target.value })} maxLength="500" /></label>
          </> : modal === 'category' ? (
            <label>Category name<input value={categoryForm.name} onChange={event => setCategoryForm({ name: event.target.value })} placeholder="e.g. Home & Living" required maxLength="80" autoFocus /></label>
          ) : <>
            <label>Product name<input value={productForm.name} onChange={event => setProductForm({ ...productForm, name: event.target.value })} required maxLength="120" placeholder="e.g. Wireless headphones" /></label>
            <div className="form-two">
              <label>SKU<input value={productForm.sku} onChange={event => setProductForm({ ...productForm, sku: event.target.value })} maxLength="60" placeholder="QC-1001" /></label>
              <label>Category<select value={productForm.category} onChange={event => setProductForm({ ...productForm, category: event.target.value })} required>
                <option value="" disabled>Select a category</option>{categories.map(category => <option key={category.id} value={category.name}>{category.name}</option>)}
              </select></label>
            </div>
            <div className="form-two">
              <label>Price (₹)<input type="number" min="0" step="0.01" value={productForm.price} onChange={event => setProductForm({ ...productForm, price: event.target.value })} required /></label>
              <label>Stock quantity<input type="number" min="0" step="1" value={productForm.stock} onChange={event => setProductForm({ ...productForm, stock: event.target.value })} required /></label>
            </div>
          </>}
          <div className="dialog-actions">
            <button type="button" className="button secondary" onClick={() => setModal('')} disabled={modal === 'import' && importBusy}>Cancel</button>
            <button className="button primary" disabled={modal === 'import' && (importBusy || (importPreview && !importPreview.canImport))}>{modal === 'import' ? (importBusy ? 'Please wait…' : importPreview?.canImport ? `Import ${importPreview.validRows} records` : 'Preview CSV') : modal === 'order' ? 'Create order' : modal === 'category' ? (categoryEditing ? 'Save changes' : 'Add category') : modal === 'customer' ? (customerEditing ? 'Save changes' : 'Add customer') : editing ? 'Save changes' : 'Add product'}</button>
          </div>
        </form>
      </div>}
      {orderDetailState !== 'idle' ? <OrderDetailsDrawer
        order={selectedOrder}
        state={orderDetailState}
        error={orderDetailError}
        returnPage={returnPage}
        onBack={closeOrderDetails}
        onRetry={() => requestedOrder && openOrderDetails(requestedOrder)}
        onStatusChange={updateOrderStatus}
      /> : null}
      {toast && <div className="toast"><CheckCircle2 size={17} />{toast}</div>}
    </div>
  );
}

function AuthPage({ mode, setMode, onSubmit, busy, error, showPassword, setShowPassword }) {
  return <div className="auth-shell"><div className="auth-art"><div className="brand brand-light"><span className="brand-mark"><ShoppingBag size={20} /></span><span>quickcart<span className="brand-sub"> intelligence</span></span></div><div className="art-copy"><div className="eyebrow"><Sparkles size={14} /> BUSINESS INTELLIGENCE PLATFORM</div><h1>Make every<br /><em>move count.</em></h1><p>One connected workspace to understand your sales, manage your store and make smarter decisions.</p><div className="art-stats"><div><strong>360°</strong><span>Business visibility</span></div><div><strong>LIVE</strong><span>Order activity</span></div><div><strong>SECURE</strong><span>Protected access</span></div></div></div><div className="art-footer">QUICKCART INTELLIGENCE <span>·</span> YOUR BUSINESS, IN FOCUS</div><div className="art-orb orb-one" /><div className="art-orb orb-two" /></div><div className="auth-panel"><form className="auth-form" onSubmit={onSubmit}><div className="mobile-brand brand"><span className="brand-mark"><ShoppingBag size={18} /></span> quickcart</div><div className="eyebrow">{mode === 'login' ? 'WELCOME BACK' : 'CREATE YOUR WORKSPACE'}</div><h2>{mode === 'login' ? 'Sign in to your account' : 'Start with QuickCart'}</h2><p className="subtext">{mode === 'login' ? 'Enter your details to access your business dashboard.' : 'Create an account to manage your store in one place.'}</p>{mode === 'register' && <label>Full name<input name="name" placeholder="Your full name" required minLength="2" maxLength="80" autoComplete="name" /></label>}<label>Email address<input name="email" type="email" placeholder="you@company.com" required maxLength="254" autoComplete="email" /></label><label>Password<div className="password-wrap"><input name="password" type={showPassword ? 'text' : 'password'} placeholder="At least 8 characters" required minLength="8" maxLength="72" autoComplete={mode === 'login' ? 'current-password' : 'new-password'} /><button type="button" className="icon-button password-toggle" onClick={() => setShowPassword(value => !value)} aria-label={showPassword ? 'Hide password' : 'Show password'}>{showPassword ? <EyeOff size={17} /> : <Eye size={17} />}</button></div></label>{error && <div className="form-error"><AlertCircle size={16} />{error}</div>}<button className="button primary full" disabled={busy}>{busy ? 'Please wait…' : mode === 'login' ? 'Sign in to workspace' : 'Create account'} <span>→</span></button><div className="auth-switch">{mode === 'login' ? 'New to QuickCart?' : 'Already have an account?'} <button type="button" onClick={() => { setMode(mode === 'login' ? 'register' : 'login'); }}>{mode === 'login' ? 'Create account' : 'Sign in'}</button></div><div className="auth-security"><ShieldCheck size={15} /> Passwords are securely hashed. Your session is protected.</div></form></div></div>;
}

function pageDescription(page, emptyWorkspace) {
  if (page === 'Overview' && emptyWorkspace) return 'Your analytics dashboard is ready. Start by adding your first order or importing your sales data.';
  return ({
    Overview: 'A clear picture of your store performance.',
    Orders: 'Track, search and manage your recorded orders.',
    Products: 'Manage your catalogue, pricing and inventory.',
    Customers: 'Understand the people buying from your store.',
    Analytics: 'Explore revenue and category performance.',
    Categories: 'See how sales are distributed across categories.',
    Reports: 'Export reports or import products, categories, customers and orders from CSV.',
    Settings: 'Manage account and workspace preferences.',
    Account: 'Manage your authenticated profile and security.',
    Notifications: 'Stay up to date with store activity.'
  })[page] || 'Manage your QuickCart workspace.';
}

function filterDaily(data, period) {
  if (period === 'All time') return data;
  const from = new Date();
  from.setDate(from.getDate() - (period === '7 days' ? 7 : 30) + 1);
  return data.filter(item => new Date(item.date) >= from);
}

function Metric({ icon: Icon, label, value, hint, tint }) {
  return <section className="metric-card"><div className={`metric-icon ${tint}`}><Icon size={19} /></div><div className="metric-label">{label}</div><strong>{value}</strong><small>{hint}</small></section>;
}

function PanelTitle({ title, desc, action }) {
  return <div className="panel-head"><div><h3>{title}</h3><p>{desc}</p></div>{action}</div>;
}

function Empty({ icon: Icon, title, text, action }) {
  return <div className="empty-state"><div className="empty-icon"><Icon size={22} /></div><strong>{title}</strong><p>{text}</p>{action}</div>;
}

function CategoryBreakdown({ categories: categoryRows, totalRevenue }) {
  return categoryRows.length ? <div className="category-breakdown">{categoryRows.map((item, index) => <div className="breakdown-row" key={item.category}><div className="breakdown-label"><i style={{ background: palette[index % palette.length] }} /><span>{item.category}</span><strong>{money(item.revenue)}</strong></div><div className="progress-track"><i style={{ width: `${totalRevenue ? Number(item.revenue) / totalRevenue * 100 : 0}%`, background: palette[index % palette.length] }} /></div></div>)}</div> : <Empty icon={Tag} title="No category data" text="Record orders to compare categories." />;
}

function OrderTable({ rows, onOrderClick }) {
  return rows.length ? <div className="table-scroll"><table><thead><tr><th>ORDER ID</th><th>CUSTOMER</th><th>CATEGORY</th><th>DATE</th><th>AMOUNT</th><th>STATUS</th></tr></thead><tbody>{rows.map(order => <tr key={order.id}><td><button className="order-id order-id-link" onClick={() => onOrderClick(order)} aria-label={`View order QC-${String(order.id).padStart(5, '0')}`} title="View order details">#QC-{String(order.id).padStart(5, '0')}</button>{order.demoData && <span className="demo-label">DEMO</span>}</td><td><div className="customer-cell"><div className="avatar pale">{(order.customerName || '?').slice(0, 1).toUpperCase()}</div><strong>{order.customerName}</strong></div></td><td>{order.category}</td><td>{dateFmt(order.createdAt)}</td><td className="amount">{money(order.amount)}</td><td><span className={`status-badge ${(order.status || '').toLowerCase() === 'completed' ? 'good' : 'neutral'}`}>{order.status || 'Recorded'}</span></td></tr>)}</tbody></table></div> : <Empty icon={ShoppingBag} title="No orders found" text="When orders are recorded, they will appear here." />;
}

function OrderDetailsDrawer({ order, state, error, returnPage, onBack, onRetry, onStatusChange }) {
  useEffect(() => {
    function handleKeyDown(event) {
      if (event.key === 'Escape') onBack();
    }
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [onBack]);

  const orderNumber = order ? `#QC-${String(order.id).padStart(5, '0')}` : '';
  return <div className="order-drawer-scrim" onMouseDown={event => { if (event.target === event.currentTarget) onBack(); }}>
    <aside className="order-drawer" role="dialog" aria-modal="true" aria-labelledby="order-details-title">
      <header className="order-drawer-header">
        <button className="button secondary order-back" onClick={onBack}><ChevronLeft size={16} /> Back to {returnPage}</button>
        <button className="icon-button" onClick={onBack} aria-label="Close order details"><X size={19} /></button>
      </header>
      {state === 'loading' && <div className="order-detail-state" role="status"><span className="spinner" /><strong>Loading order details…</strong><p>Fetching the latest saved order from your workspace.</p></div>}
      {state === 'not-found' && <div className="order-detail-state" role="alert"><div className="empty-icon"><ShoppingBag size={22} /></div><h2 id="order-details-title">Order not found</h2><p>This order may have been removed or belongs to a different data view.</p><button className="button secondary" onClick={onBack}>Return to {returnPage}</button></div>}
      {state === 'error' && <div className="order-detail-state" role="alert"><div className="empty-icon"><AlertCircle size={22} /></div><h2 id="order-details-title">Could not load order</h2><p>{error}</p><div className="order-error-actions"><button className="button secondary" onClick={onBack}>Back to {returnPage}</button><button className="button primary" onClick={onRetry}>Try again</button></div></div>}
      {state === 'ready' && order && <div className="order-drawer-content">
        <div className="eyebrow">ORDER DETAILS</div>
        <h1 id="order-details-title">{orderNumber}</h1>
        <p className="order-drawer-subtitle">Order information loaded from your account.</p>
        {order.demoData && <div className="order-demo-banner"><Sparkles size={16} /> Demo order · Not real customer sales</div>}
        <section className="order-detail-card">
          <div className="order-detail-heading"><div className="order-detail-icon"><ShoppingBag size={19} /></div><div><span>Order status</span>{order.demoData ? <strong className={`status-badge ${(order.status || '').toLowerCase() === 'completed' ? 'good' : 'neutral'}`}>{order.status || 'Recorded'}</strong> : <select value={order.status || 'COMPLETED'} onChange={event => onStatusChange(order, event.target.value)}><option>PENDING</option><option>PROCESSING</option><option>COMPLETED</option><option>CANCELLED</option><option>REFUNDED</option></select>}</div></div>
          <div className="order-detail-fields">
            <DetailField label="Order ID" value={orderNumber} />
            <DetailField label="Customer name" value={order.customerName} />
            <DetailField label="Category" value={order.category} />
            <DetailField label="Order date" value={order.createdAt ? new Date(order.createdAt).toLocaleString('en-IN', { dateStyle: 'medium', timeStyle: 'short' }) : '—'} />
            <DetailField label="Amount" value={money(order.amount)} highlight />
            <DetailField label="Status" value={order.status || 'Recorded'} />
          </div>
        </section>
        <div className="order-drawer-footer"><button className="button secondary" onClick={onBack}><ChevronLeft size={16} /> Back to {returnPage}</button></div>
      </div>}
    </aside>
  </div>;
}

function DetailField({ label, value, highlight = false }) {
  return <div className={`order-detail-field ${highlight ? 'highlight' : ''}`}><span>{label}</span><strong>{value || '—'}</strong></div>;
}

function CustomerTable({ customers, canManage, onEdit, onDelete }) {
  return customers.length ? <div className="table-scroll"><table><thead><tr><th>CUSTOMER</th><th>ORDERS</th><th>TOTAL SPENT</th><th>LAST ORDER</th><th>SEGMENT</th>{canManage && <th />}</tr></thead><tbody>{customers.map(customer => <tr key={customer.id}><td><div className="customer-cell"><div className="avatar pale">{customer.name.slice(0, 1).toUpperCase()}</div><div><strong>{customer.name}</strong>{customer.email && <small>{customer.email}</small>}</div></div></td><td>{customer.orders}</td><td className="amount">{money(customer.spent)}</td><td>{dateFmt(customer.last)}</td><td><span className="status-badge good">{customer.orders > 3 ? 'Returning' : 'Customer'}</span></td>{canManage && <td><div className="row-actions"><button className="icon-button" onClick={() => onEdit(customer)} title="Edit customer"><Pencil size={15} /></button><button className="icon-button danger-icon" onClick={() => onDelete(customer)} title="Delete customer"><Trash2 size={15} /></button></div></td>}</tr>)}</tbody></table></div> : <Empty icon={Users} title="No customers found" text="No matching customer profiles in this data view." />;
}

function UnknownCustomerTable({ customers, onConfirm }) {
  return <div className="table-scroll"><table>
    <thead><tr><th>CUSTOMER</th><th>REAL ORDERS</th><th>DEMO ORDERS</th><th>REVIEW</th></tr></thead>
    <tbody>{customers.map(customer => <tr key={customer.id}>
      <td><div className="customer-cell"><div className="avatar pale">{customer.name.slice(0, 1).toUpperCase()}</div>
        <div><strong>{customer.name}</strong>{customer.email && <small>{customer.email}</small>}</div></div></td>
      <td>{customer.realOrders}</td>
      <td>{customer.demoOrders}</td>
      <td><button className="button secondary" onClick={() => onConfirm(customer)}>Confirm as real</button></td>
    </tr>)}</tbody>
  </table></div>;
}

function ReportCard({ icon: Icon, title, desc, onClick }) {
  return <div className="report-card"><div className="report-icon"><Icon size={18} /></div><h3>{title}</h3><p>{desc}</p><button className="button secondary" onClick={onClick}><Download size={15} /> Export CSV</button></div>;
}

function ImportCard({ icon: Icon, title, desc, onClick, disabled = false }) {
  return <div className={`report-card import-card ${disabled ? 'disabled' : ''}`}>
    <div className="report-icon"><Icon size={18} /></div>
    <h3>{title}</h3>
    <p>{desc}</p>
    <button className="button secondary" onClick={onClick} disabled={disabled}>
      <Upload size={15} /> {disabled ? 'Admin access required' : 'Import CSV'}
    </button>
  </div>;
}
