// @vitest-environment jsdom
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent, act } from '@testing-library/react';
import { ExamplesModal } from '../src/modals/ExamplesModal';
import * as apiClient from '../src/api/client';
import * as desktop from '../src/desktop';

describe('ExamplesModal Component', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    localStorage.clear();
  });

  it('renders null when isOpen is false', () => {
    const { container } = render(
      <ExamplesModal
        isOpen={false}
        onClose={vi.fn()}
        onSelectExample={vi.fn()}
      />,
    );
    expect(container.firstChild).toBeNull();
  });

  it('renders modal dialog with header, search, category pills, and all examples when open', async () => {
    render(
      <ExamplesModal
        isOpen={true}
        onClose={vi.fn()}
        onSelectExample={vi.fn()}
      />,
    );

    expect(screen.getByText('Example Circuits Library')).toBeDefined();
    expect(screen.getByPlaceholderText(/search examples/i)).toBeDefined();
    expect(screen.getByText('Open Folder in Explorer')).toBeDefined();

    // Wait for lazy offline fallback examples to load
    expect(await screen.findByText('DC-DC Buck Converter (Sampled 0.5ms Control)')).toBeDefined();
    expect(screen.getByText('Closed-Loop SPWM Inverter with Dead-Time (50 Hz)')).toBeDefined();

    // Category pills
    const allPill = Array.from(document.querySelectorAll<HTMLButtonElement>('.category-pill')).find(
      (b) => b.textContent?.includes('All'),
    );
    expect(allPill).toBeDefined();
    const pills = document.querySelectorAll('.category-pill');
    expect(pills.length).toBe(5);
  });

  it('uses remote /examples API directly when available without requiring offline fallback', async () => {
    const listSpy = vi.spyOn(apiClient, 'listExamplesApi').mockResolvedValue([
      {
        id: 'remote_demo',
        name: 'Remote API Demo Converter',
        category: 'Power Electronics',
        description: 'Loaded from backend REST API',
        content: 'tDURATION 1e-3',
        custom: false,
      },
    ]);

    render(
      <ExamplesModal
        isOpen={true}
        onClose={vi.fn()}
        onSelectExample={vi.fn()}
      />,
    );

    expect(await screen.findByText('Remote API Demo Converter')).toBeDefined();
    expect(listSpy).toHaveBeenCalledTimes(1);
    expect(screen.queryByText('DC-DC Buck Converter (Sampled 0.5ms Control)')).toBeNull();
  });

  it('filters examples by search query', async () => {
    render(
      <ExamplesModal
        isOpen={true}
        onClose={vi.fn()}
        onSelectExample={vi.fn()}
      />,
    );

    await screen.findByText('DC-DC Buck Converter (Sampled 0.5ms Control)');

    const input = screen.getByPlaceholderText(/search examples/i);
    fireEvent.change(input, { target: { value: 'resonant' } });

    expect(screen.getByText('RLC Resonant Circuit')).toBeDefined();
    expect(screen.queryByText('DC-DC Buck Converter (Sampled 0.5ms Control)')).toBeNull();

    // Clear search
    const clearBtn = screen.getByTitle('Clear search');
    fireEvent.click(clearBtn);

    expect(screen.getByText('DC-DC Buck Converter (Sampled 0.5ms Control)')).toBeDefined();
  });

  it('filters examples by category selection', async () => {
    render(
      <ExamplesModal
        isOpen={true}
        onClose={vi.fn()}
        onSelectExample={vi.fn()}
      />,
    );

    await screen.findByText('DC-DC Buck Converter (Sampled 0.5ms Control)');

    const analogPill = Array.from(document.querySelectorAll<HTMLButtonElement>('.category-pill')).find(
      (b) => b.textContent?.includes('Analog & Filter'),
    )!;
    fireEvent.click(analogPill);

    // Should show analog examples
    expect(screen.getByText('RC Low-Pass Filter')).toBeDefined();
    expect(screen.getByText('RLC Resonant Circuit')).toBeDefined();

    // Power electronics examples should be hidden
    expect(screen.queryByText('DC-DC Buck Converter (Sampled 0.5ms Control)')).toBeNull();
  });

  it('calls onSelectExample when an example card is clicked', async () => {
    const onSelect = vi.fn();
    render(
      <ExamplesModal
        isOpen={true}
        onClose={vi.fn()}
        onSelectExample={onSelect}
      />,
    );

    const buckTitle = await screen.findByText('DC-DC Buck Converter (Sampled 0.5ms Control)');
    const buckCard = buckTitle.closest('.example-card')!;
    fireEvent.click(buckCard);

    expect(onSelect).toHaveBeenCalledWith('buck', expect.any(String), expect.any(String));
  });

  it('calls onSelectExample on Enter key on an example card', async () => {
    const onSelect = vi.fn();
    render(
      <ExamplesModal
        isOpen={true}
        onClose={vi.fn()}
        onSelectExample={onSelect}
      />,
    );

    const buckTitle = await screen.findByText('DC-DC Buck Converter (Sampled 0.5ms Control)');
    const buckCard = buckTitle.closest('.example-card')!;
    fireEvent.keyDown(buckCard, { key: 'Enter' });

    expect(onSelect).toHaveBeenCalledWith('buck', expect.any(String), expect.any(String));
  });

  it('calls onClose when close button or Escape key is pressed', async () => {
    const onClose = vi.fn();
    render(
      <ExamplesModal
        isOpen={true}
        onClose={onClose}
        onSelectExample={vi.fn()}
      />,
    );

    await screen.findByText('DC-DC Buck Converter (Sampled 0.5ms Control)');

    const closeBtn = screen.getByLabelText('Close');
    fireEvent.click(closeBtn);
    expect(onClose).toHaveBeenCalledTimes(1);

    fireEvent.keyDown(window, { key: 'Escape' });
    expect(onClose).toHaveBeenCalledTimes(2);
  });

  it('invokes openExamplesFolder when Open Folder in Explorer is clicked', async () => {
    const openFolderSpy = vi.spyOn(desktop, 'openExamplesFolder').mockResolvedValue(true);

    render(
      <ExamplesModal
        isOpen={true}
        onClose={vi.fn()}
        onSelectExample={vi.fn()}
      />,
    );

    await screen.findByText('DC-DC Buck Converter (Sampled 0.5ms Control)');

    const btn = screen.getByText('Open Folder in Explorer');
    await act(async () => {
      fireEvent.click(btn);
    });

    expect(openFolderSpy).toHaveBeenCalledTimes(1);
    expect(screen.getByText(/Opened examples folder in file explorer/i)).toBeDefined();
  });

  it('triggers onAddNewExample when Add Example button is clicked', async () => {
    const onAdd = vi.fn();
    render(
      <ExamplesModal
        isOpen={true}
        onClose={vi.fn()}
        onSelectExample={vi.fn()}
        onAddNewExample={onAdd}
      />,
    );

    await screen.findByText('DC-DC Buck Converter (Sampled 0.5ms Control)');

    const addBtn = screen.getByText('Add Example');
    fireEvent.click(addBtn);
    expect(onAdd).toHaveBeenCalledTimes(1);
  });

  it('opens edit modal when clicking edit button on a card', async () => {
    render(
      <ExamplesModal
        isOpen={true}
        onClose={vi.fn()}
        onSelectExample={vi.fn()}
      />,
    );

    const editBtn = await screen.findByLabelText(/Edit DC-DC Buck Converter/i);
    fireEvent.click(editBtn);

    expect(screen.getByText('Edit Example')).toBeDefined();
  });

  it('opens themed confirmation dialog when deleting an example in browser mode', async () => {
    vi.spyOn(desktop, 'isDesktop').mockReturnValue(false);
    render(
      <ExamplesModal
        isOpen={true}
        onClose={vi.fn()}
        onSelectExample={vi.fn()}
      />,
    );

    const deleteBtn = await screen.findByLabelText(/Delete DC-DC Buck Converter/i);
    fireEvent.click(deleteBtn);

    expect(screen.getByTestId('confirm-dialog')).toBeDefined();
    fireEvent.click(screen.getByTestId('confirm-dialog-cancel'));
    expect(screen.queryByTestId('confirm-dialog')).toBeNull();
  });
});

