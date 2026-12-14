import { Link } from 'react-router-dom';

export default function CheckoutCancel() {
  return <div className="container page confirmation"><section className="panel">
    <h1>Plaćanje nije završeno</h1>
    <p>Narudžba je sačuvana. Povratak sa Stripea ne otkazuje narudžbu niti potvrđuje naplatu. Status i nastavak plaćanja dostupni su u njenim detaljima.</p>
    <Link to="/products">Nastavi kupovinu</Link>
  </section></div>;
}