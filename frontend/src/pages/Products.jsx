import { useEffect, useState } from 'react';
import { api } from '../api';

const EMPTY = { name: '', price: '', stock: '0', taxCategory: 'STANDARD' };
const CATEGORIES = ['STANDARD', 'INTERMEDIATE', 'REDUCED', 'EXEMPT'];

export default function Products() {
  const [products, setProducts] = useState([]);
  const [form, setForm] = useState(EMPTY);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [busy, setBusy] = useState(false);

  async function load() {
    try {
      setProducts(await api.products.list());
    } catch (err) {
      setError(err.message);
    }
  }

  useEffect(() => {
    load();
  }, []);

  function update(field) {
    return (event) => setForm({ ...form, [field]: event.target.value });
  }

  async function submit(event) {
    event.preventDefault();
    setError('');
    setNotice('');
    setBusy(true);
    try {
      await api.products.create({
        name: form.name,
        price: Number(form.price),
        stock: Number(form.stock),
        taxCategory: form.taxCategory,
      });
      setForm(EMPTY);
      await load();
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  }

  async function remove(id) {
    setError('');
    setNotice('');
    if (!window.confirm(`Supprimer le produit ${id} ?`)) return;
    try {
      await api.products.remove(id);
      await load();
    } catch (err) {
      setError(err.message);
    }
  }

  async function syncStock() {
    setError('');
    setNotice('');
    try {
      const result = await api.products.syncStock();
      setNotice(`${result.created} enregistrement(s) de stock créé(s).`);
      await load();
    } catch (err) {
      setError(err.message);
    }
  }

  return (
    <div className="page">
      <div className="page-header">
        <h1>Produits</h1>
        <button type="button" className="secondary" onClick={syncStock}>
          Synchroniser le stock
        </button>
      </div>
      {error && <div className="alert error">{error}</div>}
      {notice && <div className="alert info">{notice}</div>}

      <form className="card form-grid" onSubmit={submit}>
        <label>
          Nom *
          <input value={form.name} onChange={update('name')} required />
        </label>
        <label>
          Prix (TND) *
          <input
            type="number"
            min="0"
            step="0.001"
            value={form.price}
            onChange={update('price')}
            required
          />
        </label>
        <label>
          Stock initial
          <input type="number" min="0" step="1" value={form.stock} onChange={update('stock')} />
        </label>
        <label>
          Catégorie de TVA
          <select value={form.taxCategory} onChange={update('taxCategory')}>
            {CATEGORIES.map((category) => (
              <option key={category} value={category}>
                {category}
              </option>
            ))}
          </select>
        </label>
        <div className="form-actions">
          <button type="submit" disabled={busy}>
            {busy ? 'Enregistrement…' : 'Ajouter le produit'}
          </button>
        </div>
      </form>

      <table className="card table">
        <thead>
          <tr>
            <th>#</th>
            <th>Nom</th>
            <th>Prix TTC</th>
            <th>Stock</th>
            <th>TVA</th>
            <th />
          </tr>
        </thead>
        <tbody>
          {products.map((product) => (
            <tr key={product.id}>
              <td>{product.id}</td>
              <td>{product.name}</td>
              <td>{Number(product.price).toFixed(3)} TND</td>
              <td>{product.stock}</td>
              <td>{product.taxCategory}</td>
              <td>
                <button type="button" className="danger" onClick={() => remove(product.id)}>
                  Supprimer
                </button>
              </td>
            </tr>
          ))}
          {products.length === 0 && (
            <tr>
              <td colSpan="6" className="muted">
                Aucun produit.
              </td>
            </tr>
          )}
        </tbody>
      </table>
    </div>
  );
}
