import {
  Area, AreaChart, Bar, BarChart, CartesianGrid, Cell, Pie, PieChart,
  ResponsiveContainer, Tooltip, XAxis, YAxis
} from 'recharts';

const palette = ['#7667e8', '#31b6a0', '#f3a64a', '#5b9bea', '#e27b9b', '#8a98ad'];

export default function AnalyticsCharts({ kind, data, money, dateFmt }) {
  if (kind === 'revenue') {
    return <RevenueChart data={data} money={money} dateFmt={dateFmt} />;
  }
  if (kind === 'sales') {
    return <SalesChart data={data} money={money} />;
  }
  if (kind === 'categories') {
    return <CategoryDonut data={data} money={money} />;
  }
  return null;
}

function RevenueChart({ data, money, dateFmt }) {
  return <ResponsiveContainer width="100%" height="100%"><AreaChart data={data} margin={{ top: 10, right: 12, left: 0, bottom: 0 }}><defs><linearGradient id="revenueFill" x1="0" y1="0" x2="0" y2="1"><stop offset="0%" stopColor="#7869e8" stopOpacity={0.22} /><stop offset="95%" stopColor="#7869e8" stopOpacity={0} /></linearGradient></defs><CartesianGrid stroke="#edf0f5" vertical={false} /><XAxis dataKey="date" tickFormatter={value => new Date(value).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' })} tickLine={false} axisLine={false} tick={{ fill: '#9299aa', fontSize: 11 }} /><YAxis tickFormatter={value => `₹${value >= 1000 ? `${(value / 1000).toFixed(0)}k` : value}`} tickLine={false} axisLine={false} tick={{ fill: '#9299aa', fontSize: 11 }} width={55} /><Tooltip formatter={value => money(value)} labelFormatter={dateFmt} /><Area type="monotone" dataKey="revenue" stroke="#7869e8" strokeWidth={2.5} fill="url(#revenueFill)" activeDot={{ r: 5, strokeWidth: 0 }} /></AreaChart></ResponsiveContainer>;
}

function SalesChart({ data, money }) {
  return <ResponsiveContainer width="100%" height="100%"><BarChart data={data}><CartesianGrid stroke="#edf0f5" vertical={false} /><XAxis dataKey="date" tick={{ fontSize: 11 }} /><YAxis tickFormatter={value => `₹${value}`} /><Tooltip formatter={money} /><Bar dataKey="revenue" fill="#7869e8" radius={[6, 6, 0, 0]} /></BarChart></ResponsiveContainer>;
}

function CategoryDonut({ data, money }) {
  return <><div className="donut-wrap"><ResponsiveContainer width="100%" height="100%"><PieChart><Pie data={data} dataKey="revenue" nameKey="category" innerRadius="62%" outerRadius="86%" paddingAngle={3} stroke="none">{data.map((item, index) => <Cell key={item.category} fill={palette[index % palette.length]} />)}</Pie><Tooltip formatter={money} /></PieChart></ResponsiveContainer><div className="donut-center"><strong>{data.length}</strong><span>Categories</span></div></div><div className="legend-list">{data.slice(0, 4).map((item, index) => <div key={item.category}><span><i style={{ background: palette[index % palette.length] }} />{item.category}</span><strong>{money(item.revenue)}</strong></div>)}</div></>;
}
