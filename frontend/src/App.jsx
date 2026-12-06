import { NavLink, Navigate, Route, Routes, useNavigate } from 'react-router-dom';
import { clearToken, getToken } from './api';
import Login from './pages/Login.jsx';
import Clients from './pages/Clients.jsx';
import Products from './pages/Products.jsx';
import Invoices from './pages/Invoices.jsx';

function RequireAuth({ children }) {
  return getToken() ? children : <Navigate to="/login" replace />;
}

function Layout({ children }) {
  const navigate = useNavigate();
  function logout() {
    clearToken();
    navigate('/login');
  }
  return (
    <div className="app-shell">
      <header className="topbar">
        <div className="brand">FactureStock</div>
        <nav>
          <NavLink to="/clients">Clients</NavLink>
          <NavLink to="/products">Produits</NavLink>
          <NavLink to="/invoices">Factures</NavLink>
        </nav>
        <button type="button" className="link-button" onClick={logout}>
          Déconnexion
        </button>
      </header>
      <main className="content">{children}</main>
    </div>
  );
}

export default function App() {
  return (
    <Routes>
      <Route path="/login" element={<Login />} />
      <Route
        path="/clients"
        element={
          <RequireAuth>
            <Layout>
              <Clients />
            </Layout>
          </RequireAuth>
        }
      />
      <Route
        path="/products"
        element={
          <RequireAuth>
            <Layout>
              <Products />
            </Layout>
          </RequireAuth>
        }
      />
      <Route
        path="/invoices"
        element={
          <RequireAuth>
            <Layout>
              <Invoices />
            </Layout>
          </RequireAuth>
        }
      />
      <Route path="*" element={<Navigate to={getToken() ? '/invoices' : '/login'} replace />} />
    </Routes>
  );
}
