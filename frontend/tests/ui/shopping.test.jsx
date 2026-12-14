import { screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { t } from '../../src/i18n/bs.js';
import { renderApp } from './renderApp.jsx';

const signedIn = () => localStorage.setItem('aishop.session', JSON.stringify(1));

const cartLink = () => screen.getByRole('link', { name: /^Korpa:/ });

describe('shopping flow', () => {
  it('adds a product from the catalog, changes the quantity and places an order', async () => {
    signedIn();
    const { user } = renderApp('/products');

    const addButtons = await screen.findAllByRole('button', { name: /^Dodaj .+ u korpu$/ });
    const card = addButtons[0].closest('article');
    const productName = within(card).getByRole('heading').textContent;
    await user.click(addButtons[0]);
    await waitFor(() => expect(cartLink()).toHaveAccessibleName(/^Korpa: 1/));

    await user.click(cartLink());
    expect(await screen.findByRole('heading', { name: new RegExp(t('In the bag')) })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: productName })).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: `Povećaj količinu: ${productName}` }));
    await waitFor(() => expect(cartLink()).toHaveAccessibleName(/^Korpa: 2/));

    await user.click(screen.getByRole('link', { name: t('Continue to checkout') }));
    const form = await screen.findByRole('button', { name: t('Place demo order') });
    for (const [label, value] of [
      ['Street address', 'Ferhadija 1'],
      ['City', 'Sarajevo'],
      ['Postal code', '71000'],
      ['Phone number', '061123456'],
    ]) {
      const input = screen.getByLabelText(t(label));
      await user.clear(input);
      await user.type(input, value);
    }
    await user.click(form);

    expect(await screen.findByRole('heading', { name: t('A good find, on its way.') })).toBeInTheDocument();
    await waitFor(() => expect(cartLink()).toHaveAccessibleName(/^Korpa: 0/));
  });

  it('removes a product from the cart', async () => {
    signedIn();
    const { user } = renderApp('/products');
    const addButtons = await screen.findAllByRole('button', { name: /^Dodaj .+ u korpu$/ });
    const productName = within(addButtons[0].closest('article')).getByRole('heading').textContent;
    await user.click(addButtons[0]);
    await waitFor(() => expect(cartLink()).toHaveAccessibleName(/^Korpa: 1/));

    await user.click(cartLink());
    await user.click(await screen.findByRole('button', { name: `Ukloni: ${productName}` }));
    await waitFor(() => expect(cartLink()).toHaveAccessibleName(/^Korpa: 0/));
    expect(await screen.findByRole('link', { name: t('Discover products') })).toBeInTheDocument();
  });
});
