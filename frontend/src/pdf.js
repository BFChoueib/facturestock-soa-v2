import { jsPDF } from 'jspdf';

export function downloadInvoicePdf(invoice) {
  const doc = new jsPDF();
  let y = 20;

  doc.setFontSize(20);
  doc.text('FactureStock', 14, y);
  y += 10;
  doc.setFontSize(12);
  doc.text(`Facture ${invoice.number}`, 14, y);
  y += 6;
  doc.text(`Date : ${invoice.date}`, 14, y);
  y += 6;
  doc.text(`Client : ${invoice.client?.name ?? ''}`, 14, y);
  y += 10;

  doc.setFontSize(11);
  doc.text('Produit', 14, y);
  doc.text('Qté', 110, y);
  doc.text('Prix unitaire', 130, y);
  doc.text('Total ligne', 170, y);
  y += 4;
  doc.line(14, y, 196, y);
  y += 8;

  (invoice.lines ?? []).forEach((line) => {
    doc.text(String(line.productName ?? '').slice(0, 42), 14, y);
    doc.text(String(line.quantity), 110, y);
    doc.text(`${Number(line.unitPrice).toFixed(3)}`, 130, y);
    doc.text(`${Number(line.lineTotal).toFixed(3)}`, 170, y);
    y += 7;
  });

  y += 6;
  doc.line(14, y, 196, y);
  y += 8;
  doc.setFontSize(12);
  doc.text(`Total TTC : ${Number(invoice.total).toFixed(3)} TND`, 130, y);

  if (invoice.degraded) {
    y += 10;
    doc.setFontSize(9);
    doc.text('TVA calculée en mode dégradé (service fiscal indisponible).', 14, y);
  }

  doc.setFontSize(9);
  doc.text('Montants en dinar tunisien (TND), arrondis à 3 décimales.', 14, 285);
  doc.save(`${invoice.number}.pdf`);
}
