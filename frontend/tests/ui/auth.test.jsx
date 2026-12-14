import { screen, waitFor } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { t } from '../../src/i18n/bs.js';
import { renderApp } from './renderApp.jsx';

async function fillLogin(user, email, password) {
  await user.type(await screen.findByLabelText(t('Email address')), email);
  await user.type(screen.getByLabelText(t('Password')), password);
  await user.click(screen.getByRole('button', { name: t('Sign in') }));
}

describe('sign in', () => {
  it('shows an error for a wrong password and stays on the login page', async () => {
    const { user } = renderApp('/login');
    await fillLogin(user, 'user@aishop.test', 'wrong-password');
    expect(await screen.findByRole('alert')).toHaveTextContent(t('Invalid email or password. Newly registered mock passwords only last until reload.'));
    expect(window.location.pathname).toBe('/login');
  });

  it('signs a customer in and sends them to the store', async () => {
    const { user } = renderApp('/login');
    await fillLogin(user, 'user@aishop.test', 'User123!');
    expect(await screen.findByRole('link', { name: 'Moj korisnički račun' })).toBeInTheDocument();
    expect(window.location.pathname).toBe('/');
  });

  it('sends an administrator to the admin panel', async () => {
    const { user } = renderApp('/login');
    await fillLogin(user, 'admin@aishop.test', 'Admin123!');
    await waitFor(() => expect(window.location.pathname).toBe('/admin'));
  });

  it('redirects guests away from protected pages to the login page', async () => {
    renderApp('/account');
    await waitFor(() => expect(window.location.pathname).toBe('/login'));
    expect(await screen.findByLabelText(t('Email address'))).toBeInTheDocument();
  });
});
