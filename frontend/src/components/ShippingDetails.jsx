export default function ShippingDetails({ shipping }) {
  if (!shipping) return <p className="muted">Podaci za dostavu nisu zabilježeni za ovu narudžbu.</p>;
  const cards = [
    ['Primalac', `${shipping.firstName} ${shipping.lastName}`],
    ['Adresa', shipping.address],
    ['Grad', `${shipping.postalCode} ${shipping.city}`],
    ['Država', 'Bosna i Hercegovina'],
    ['E-mail', shipping.email],
    ['Telefon', shipping.phone]
  ];
  return <section className="shipping-details"><h3>Podaci za dostavu</h3>
    <div className="shipping-cards">{cards.map(([label, value]) => <div className="shipping-card" key={label}><small>{label}</small><strong>{value}</strong></div>)}</div>
  </section>;
}
