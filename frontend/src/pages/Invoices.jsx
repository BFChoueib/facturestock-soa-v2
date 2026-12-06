import { useEffect, useState } from 'react';
import { api } from '../api';
import { downloadInvoicePdf } from '../pdf';

export default function Invoices() {
  const [clients, setClients] = useState([]);
  const [products, setProducts] = useState([]);
  const [invoices, setInvoices] = useState([]);
  const [clientId, setClientId] = useState('');
  const [lines, setLines] = useState([{ productId: '', quantity: 1 }]);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [busy, setBusy] = useState(false);

  async function loadAll() {
    try {
      const [clientList, productList, invoiceList] = await Promise.all([
        api.clients.list(),
        api.products.list(),
        api.invoices.list(),
      ]);
      setClients(clientList);
      setProducts(productList);
      setInvoices(invoiceList);
    } catch (err) {
      setError(err.message);
    }
  }

  useEffect(() => {
    loadAll();
  }, []);

  function updateLine(index, field, value) {
    setLines((current) =>
      current.map((line, position) =>
        position === index ? { ...line, [field]: value } : line,
      ),
    );
  }

  function addLine() {
    setLines((current) => [...current, { productId: '', quantity: 1 }]);
  }

  function removeLine(index) {
    setLines((current) => current.filter((_, position) => position !== index));
  }

  async function submit(event) {
    event.preventDefault();
    setError('');
    setNotice('');
    setBusy(true);
    try {
      const payload = {
        clientId: Number(clientId),
        lines: lines.map((line) => ({
          productId: Number(line.productId),
          quantity: Number(line.quantity),
        })),
      };
      const created = await api.invoices.create(payload);
      setNotice(
        `Facture ${created.number} créée : ${Number(created.total).toFixed(3)} TND` +
          (created.degraded ? ' (TVA en mode dégradé)' : ''),
      );
      setLines([{ productId: '', quantity: 1 }]);
      await loadAll();
    } catch (err) {
      const details = Object.entries(err.errors || {})
        .map(([field, message]) => `${field}: ${message}`)
        .join(', ');
      setError(details ? `${err.message} (${details})` : err.message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="page">
      <h1>Factures</h1>
      {error && <div className="alert error">{error}</div>}
      {notice && <div className="alert info">{notice}</div>}

      <form className="card" onSubmit={submit}>
        <div className="form-grid">
          <label>
            Client *
            <select value={clientId} onChange={(e) => setClientId(e.target.value)} required>
              <option value="">— choisir —</option>
              {clients.map((client) => (
                <option key={client.id} value={client.id}>
                  {client.name}
                </option>
              ))}
            </select>
          </label>
        </div>

        <h2>Lignes</h2>
        {lines.map((line, index) => (
          <div className="line-row" key={index}>
            <select
              value={line.productId}
              onChange={(e) => updateLine(index, 'productId', e.target.value)}
              required
            >
              <option value="">— produit —</option>
              {products.map((product) => (
                <option key={product.id} value={product.id}>
                  {product.name} ({Number(product.price).toFixed(3)} TND)
                </option>
              ))}
            </select>
            <input
              type="number"
              min="1"
              step="1"
              value={line.quantity}
              onChange={(e) => updateLine(index, 'quantity', e.target.value)}
              required
            />
            <button type="button" className="secondary" onClick={() => removeLine(index)}>
              Retirer
            </button>
          </div>
        ))}

        <div className="form-actions">
          <button type="button" className="secondary" onClick={addLine}>
            Ajouter une ligne
          </button>
          <button type="submit" disabled={busy || !clientId}>
            {busy ? 'Création…' : 'Créer la facture'}
          </button>
        </div>
      </form>

      <table className="card table">
        <thead>
          <tr>
            <th>Numéro</th>
            <th>Date</th>
            <th>Client</th>
            <th>Lignes</th>
            <th>Total TTC</th>
            <th>PDF</th>
          </tr>
        </thead>
        <tbody>
          {invoices.map((invoice) => (
            <tr key={invoice.id}>
              <td>{invoice.number}</td>
              <td>{invoice.date}</td>
              <td>{invoice.client?.name}</td>
              <td>{invoice.lines?.length ?? 0}</td>
              <td>{Number(invoice.total).toFixed(3)} TND</td>
              <td>
                <button type="button" onClick={() => downloadInvoicePdf(invoice)}>
                  Télécharger
                </button>
              </td>
            </tr>
          ))}
          {invoices.length === 0 && (
            <tr>
              <td colSpan="6" className="muted">
                Aucune facture.
              </td>
            </tr>
          )}
        </tbody>
      </table>
    </div>
  );
}
