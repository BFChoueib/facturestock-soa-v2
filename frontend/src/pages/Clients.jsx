import { useEffect, useState } from 'react';
import { api } from '../api';

const EMPTY = { name: '', email: '', phone: '', address: '', taxId: '' };

export default function Clients() {
  const [clients, setClients] = useState([]);
  const [form, setForm] = useState(EMPTY);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  async function load() {
    try {
      setClients(await api.clients.list());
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
    setBusy(true);
    try {
      const payload = { ...form };
      if (!payload.taxId) delete payload.taxId;
      await api.clients.create(payload);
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
    if (!window.confirm(`Supprimer le client ${id} ?`)) return;
    try {
      await api.clients.remove(id);
      await load();
    } catch (err) {
      setError(err.message);
    }
  }

  return (
    <div className="page">
      <h1>Clients</h1>
      {error && <div className="alert error">{error}</div>}

      <form className="card form-grid" onSubmit={submit}>
        <label>
          Nom *
          <input value={form.name} onChange={update('name')} required />
        </label>
        <label>
          E-mail
          <input type="email" value={form.email} onChange={update('email')} />
        </label>
        <label>
          Téléphone
          <input value={form.phone} onChange={update('phone')} placeholder="+216 12 345 678" />
        </label>
        <label>
          Adresse
          <input value={form.address} onChange={update('address')} />
        </label>
        <label>
          Matricule fiscal (optionnel)
          <input value={form.taxId} onChange={update('taxId')} placeholder="1234567A" />
        </label>
        <div className="form-actions">
          <button type="submit" disabled={busy}>
            {busy ? 'Enregistrement…' : 'Ajouter le client'}
          </button>
        </div>
      </form>

      <table className="card table">
        <thead>
          <tr>
            <th>#</th>
            <th>Nom</th>
            <th>E-mail</th>
            <th>Téléphone</th>
            <th>Matricule fiscal</th>
            <th />
          </tr>
        </thead>
        <tbody>
          {clients.map((client) => (
            <tr key={client.id}>
              <td>{client.id}</td>
              <td>{client.name}</td>
              <td>{client.email || '—'}</td>
              <td>{client.phone || '—'}</td>
              <td>{client.taxId || '—'}</td>
              <td>
                <button type="button" className="danger" onClick={() => remove(client.id)}>
                  Supprimer
                </button>
              </td>
            </tr>
          ))}
          {clients.length === 0 && (
            <tr>
              <td colSpan="6" className="muted">
                Aucun client.
              </td>
            </tr>
          )}
        </tbody>
      </table>
    </div>
  );
}
