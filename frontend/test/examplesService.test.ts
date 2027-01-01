import { describe, it, expect, vi, beforeEach } from 'vitest';
import * as client from '../src/api/client';
import {
  loadAllExamples,
  addExample,
  updateExample,
  deleteExample,
} from '../src/model/examplesService';

describe('examplesService', () => {
  beforeEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
  });

  it('loads built-in examples as fallback when backend is unreachable', async () => {
    vi.spyOn(client, 'listExamplesApi').mockRejectedValue(new Error('Network error'));

    const list = await loadAllExamples();
    expect(list.length).toBeGreaterThanOrEqual(13);
    expect(list.some((e) => e.id === 'buck')).toBe(true);
  });

  it('loads examples from backend when available', async () => {
    const mockRemote = [
      {
        id: 'remote_buck',
        name: 'Remote Buck',
        category: 'Power Electronics',
        description: 'From disk',
        content: 'tDURATION 0.01\n',
      },
    ];
    vi.spyOn(client, 'listExamplesApi').mockResolvedValue(mockRemote);

    const list = await loadAllExamples();
    expect(list.some((e) => e.id === 'remote_buck')).toBe(true);
  });

  it('adds an example and persists to localStorage', async () => {
    vi.spyOn(client, 'createExampleApi').mockRejectedValue(new Error('Offline'));

    const created = await addExample({
      name: 'Custom Inverter',
      category: 'Inverters',
      description: 'Single phase bridge',
      content: 'tDURATION 0.05\n',
    });

    expect(created.name).toBe('Custom Inverter');
    expect(created.custom).toBe(true);

    const all = await loadAllExamples();
    expect(all.some((e) => e.name === 'Custom Inverter')).toBe(true);
  });

  it('updates an existing example', async () => {
    vi.spyOn(client, 'updateExampleApi').mockResolvedValue({
      id: 'buck',
      name: 'Updated Buck Title',
      category: 'Power Electronics',
      description: 'New desc',
      filename: 'buck.ipes',
      content: 'tDURATION 0.03\n',
    });

    const updated = await updateExample('buck', {
      name: 'Updated Buck Title',
      description: 'New desc',
    });

    expect(updated?.name).toBe('Updated Buck Title');
  });

  it('deletes an example', async () => {
    vi.spyOn(client, 'deleteExampleApi').mockResolvedValue(undefined);

    await addExample({
      id: 'to_be_deleted',
      name: 'To Delete',
      category: 'Test',
      description: 'Test',
      content: 'tDURATION 0.01\n',
    });

    let all = await loadAllExamples();
    expect(all.some((e) => e.id === 'to_be_deleted')).toBe(true);

    await deleteExample('to_be_deleted');
    all = await loadAllExamples();
    expect(all.some((e) => e.id === 'to_be_deleted')).toBe(false);
  });

  it('does not load lazy built-in bundle when REST returns built-ins and custom examples', async () => {
    vi.resetModules();
    const examplesModuleFactory = vi.fn(() => ({
      EXAMPLES: [
        {
          id: 'buck',
          name: 'Built-in Buck',
          category: 'DC-DC',
          description: 'Fallback',
          content: 'BUILTIN',
        },
      ],
    }));
    vi.doMock('../src/model/examples', examplesModuleFactory);
    const freshClient = await import('../src/api/client');
    vi.spyOn(freshClient, 'listExamplesApi').mockResolvedValue([
      {
        id: 'remote_builtin',
        name: 'Remote Built-in',
        category: 'DC-DC',
        description: 'From backend',
        content: 'tDURATION 0.01\n',
        custom: false,
      },
      {
        id: 'remote_custom',
        name: 'Remote Custom',
        category: 'Custom',
        description: 'User example',
        content: 'tDURATION 0.02\n',
        custom: true,
      },
    ]);

    const { loadAllExamples: loadFresh } = await import('../src/model/examplesService');
    const list = await loadFresh();

    expect(examplesModuleFactory).not.toHaveBeenCalled();
    expect(list.map((e) => e.id)).toEqual(['remote_builtin', 'remote_custom']);
    vi.doUnmock('../src/model/examples');
  });

  it('merges lazy built-ins when REST returns only custom examples and lets custom override matching IDs', async () => {
    vi.resetModules();
    const examplesModuleFactory = vi.fn(() => ({
      EXAMPLES: [
        {
          id: 'buck',
          name: 'Built-in Buck',
          category: 'DC-DC',
          description: 'Original built-in',
          content: 'BUILTIN_BUCK',
        },
        {
          id: 'boost',
          name: 'Built-in Boost',
          category: 'DC-DC',
          description: 'Original boost',
          content: 'BUILTIN_BOOST',
        },
      ],
    }));
    vi.doMock('../src/model/examples', examplesModuleFactory);
    const freshClient = await import('../src/api/client');
    vi.spyOn(freshClient, 'listExamplesApi').mockResolvedValue([
      {
        id: 'buck',
        name: 'Custom Buck Override',
        category: 'Custom',
        description: 'Overridden',
        content: 'CUSTOM_BUCK',
        custom: true,
      },
      {
        id: 'user_only',
        name: 'User Only',
        category: 'Custom',
        description: 'Only in REST',
        content: 'USER_ONLY',
        custom: true,
      },
    ]);

    const { loadAllExamples: loadFresh } = await import('../src/model/examplesService');
    const list = await loadFresh();

    expect(examplesModuleFactory).toHaveBeenCalledTimes(1);
    expect(list.find((e) => e.id === 'boost')?.name).toBe('Built-in Boost');
    expect(list.find((e) => e.id === 'buck')).toMatchObject({
      name: 'Custom Buck Override',
      content: 'CUSTOM_BUCK',
      custom: true,
    });
    expect(list.find((e) => e.id === 'user_only')?.custom).toBe(true);
    vi.doUnmock('../src/model/examples');
  });

  it('loads lazy built-ins when REST fails', async () => {
    vi.resetModules();
    const examplesModuleFactory = vi.fn(() => ({
      EXAMPLES: [
        {
          id: 'buck',
          name: 'Built-in Buck',
          category: 'DC-DC',
          description: 'Fallback',
          content: 'BUILTIN_BUCK',
        },
      ],
    }));
    vi.doMock('../src/model/examples', examplesModuleFactory);
    const freshClient = await import('../src/api/client');
    vi.spyOn(freshClient, 'listExamplesApi').mockRejectedValue(new Error('Offline'));

    const { loadAllExamples: loadFresh } = await import('../src/model/examplesService');
    const list = await loadFresh();

    expect(examplesModuleFactory).toHaveBeenCalledTimes(1);
    expect(list).toHaveLength(1);
    expect(list[0]).toMatchObject({ id: 'buck', custom: false });
    vi.doUnmock('../src/model/examples');
  });
});
