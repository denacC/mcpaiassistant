import test from 'node:test';
import assert from 'node:assert/strict';
import { readdirSync } from 'node:fs';
import { productImage } from '../src/utils/productImages.js';

test('known product uses the local image regardless of database URL', () => {
  assert.equal(productImage({ name: 'Corsair K100 RGB', imageUrl: 'https://example.com/x.jpg' }), '/products/corsair-k100.jpg');
  assert.equal(productImage({ name: '  sony wh-1000xm5 ' }), '/products/sony-wh-1000xm5.png');
});

test('unknown product falls back to the stored URL, then empty', () => {
  assert.equal(productImage({ name: 'Nepoznat', imageUrl: 'https://example.com/x.jpg' }), 'https://example.com/x.jpg');
  assert.equal(productImage({ name: 'Nepoznat' }), '');
});

test('every mapped image file exists in public/products', () => {
  const files = new Set(readdirSync(new URL('../public/products/', import.meta.url)));
  for (const name of ['Corsair K100 RGB', 'HyperX Cloud II', 'Microsoft Designer Compact Keyboard', 'Apple MacBook Air 13 M3', 'JBL Tune 500']) {
    assert.ok(files.has(productImage({ name }).replace('/products/', '')), name);
  }
});
