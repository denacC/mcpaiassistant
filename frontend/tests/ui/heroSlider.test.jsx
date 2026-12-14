import { fireEvent, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import HeroSlider, { SLIDES } from '../../src/components/HeroSlider.jsx';

const products = [
  { id: 7, name: SLIDES[0].name },
  { id: 9, name: `${SLIDES[2].name} Plava` },
];

function renderSlider() {
  const user = userEvent.setup();
  const view = render(<MemoryRouter><HeroSlider products={products} /></MemoryRouter>);
  return { user, ...view };
}

const activeSlide = () => screen.getAllByRole('group', { hidden: true }).find(slide => slide.getAttribute('aria-hidden') === 'false');

describe('HeroSlider', () => {
  it('renders one slide per entry and shows only the first one', () => {
    renderSlider();
    const slides = screen.getAllByRole('group', { hidden: true });
    expect(slides).toHaveLength(SLIDES.length);
    expect(activeSlide()).toHaveAccessibleName(`1 od ${SLIDES.length}: ${SLIDES[0].name}`);
    expect(slides.filter(slide => slide.getAttribute('aria-hidden') === 'true')).toHaveLength(SLIDES.length - 1);
  });

  it('has no visible text apart from the screen-reader heading', () => {
    const { container } = renderSlider();
    const heading = screen.getByRole('heading', { level: 1 });
    expect(heading).toHaveClass('hs-sr-only');
    const text = container.textContent.replace(heading.textContent, '').trim();
    expect(text).toBe('');
  });

  it('links slides to matching catalog products and falls back to the catalog', () => {
    renderSlider();
    const links = screen.getAllByRole('link', { hidden: true });
    expect(links[0]).toHaveAttribute('href', '/products/7');
    expect(links[1]).toHaveAttribute('href', '/products');
    expect(links[2]).toHaveAttribute('href', '/products/9');
  });

  it('moves between slides with the arrow buttons, wrapping around', async () => {
    const { user } = renderSlider();
    await user.click(screen.getByRole('button', { name: 'Sljedeći slajd' }));
    expect(activeSlide()).toHaveAccessibleName(`2 od ${SLIDES.length}: ${SLIDES[1].name}`);
    await user.click(screen.getByRole('button', { name: 'Prethodni slajd' }));
    await user.click(screen.getByRole('button', { name: 'Prethodni slajd' }));
    expect(activeSlide()).toHaveAccessibleName(`${SLIDES.length} od ${SLIDES.length}: ${products[1].name}`);
  });

  it('jumps to a slide from its progress bar and marks it as current', async () => {
    const { user } = renderSlider();
    const bar = screen.getByRole('button', { name: `Prikaži slajd 3: ${products[1].name}` });
    await user.click(bar);
    expect(bar).toHaveAttribute('aria-current', 'true');
    expect(within(activeSlide()).getByRole('link')).toHaveAttribute('href', '/products/9');
  });

  it('supports arrow keys', () => {
    renderSlider();
    const region = screen.getByRole('region', { name: 'Izdvojeni proizvodi' });
    fireEvent.keyDown(region, { key: 'ArrowRight' });
    expect(activeSlide()).toHaveAccessibleName(`2 od ${SLIDES.length}: ${SLIDES[1].name}`);
    fireEvent.keyDown(region, { key: 'ArrowLeft' });
    expect(activeSlide()).toHaveAccessibleName(`1 od ${SLIDES.length}: ${SLIDES[0].name}`);
  });

  it('advances when the active progress bar finishes and pauses while hovered', () => {
    renderSlider();
    const region = screen.getByRole('region', { name: 'Izdvojeni proizvodi' });
    expect(region).toHaveAttribute('data-paused', 'false');
    fireEvent.pointerEnter(region, { pointerType: 'mouse' });
    expect(region).toHaveAttribute('data-paused', 'true');
    fireEvent.pointerLeave(region);
    fireEvent.animationEnd(region.querySelector('.hs-bar.is-active .hs-bar-fill'));
    expect(activeSlide()).toHaveAccessibleName(`2 od ${SLIDES.length}: ${SLIDES[1].name}`);
  });
});
