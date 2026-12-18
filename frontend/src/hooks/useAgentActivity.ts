/**
 * Tracks external / MCP WebSocket circuit mutations for the live "AI Presence"
 * banner and bounded Activity Log ring buffer.
 */
import { useCallback, useEffect, useRef, useState } from 'react';
import type { ChangeMessage } from '../model/types';

export interface AgentActivityEntry {
  id: string;
  timestamp: string;
  operation: string;
  summary: string;
  targets: string[];
  modelVersion: number;
}

const MAX_LOG_ENTRIES = 50;
const AUTO_IDLE_MS = 10000;

function extractTargets(payload: unknown): string[] {
  if (!payload || typeof payload !== 'object') return [];
  const obj = payload as Record<string, unknown>;
  const targets: string[] = [];
  if (typeof obj.name === 'string' && obj.name.trim()) targets.push(obj.name.trim());
  if (typeof obj.componentName === 'string' && obj.componentName.trim()) {
    targets.push(obj.componentName.trim());
  }
  if (Array.isArray(obj.components)) {
    for (const c of obj.components) {
      if (c && typeof c === 'object' && typeof (c as { name?: unknown }).name === 'string') {
        targets.push((c as { name: string }).name);
      }
    }
  }
  return Array.from(new Set(targets));
}

function summarizeOperation(operation: string, targets: string[]): string {
  const op = operation || 'edit';
  if (targets.length > 0) {
    return `${op}: ${targets.slice(0, 3).join(', ')}${targets.length > 3 ? ` (+${targets.length - 3})` : ''}`;
  }
  return `Circuit updated (${op})`;
}

export function useAgentActivity() {
  const [entries, setEntries] = useState<AgentActivityEntry[]>([]);
  const [isActive, setIsActive] = useState(false);
  const [highlightedComponents, setHighlightedComponents] = useState<string[]>([]);
  const timerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  const recordExternalChange = useCallback((msg: ChangeMessage) => {
    const targets = extractTargets(msg.payload);
    const summary = summarizeOperation(msg.operation, targets);
    const entry: AgentActivityEntry = {
      id: `act_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
      timestamp: new Date().toLocaleTimeString(),
      operation: msg.operation || 'edit',
      summary,
      targets,
      modelVersion: msg.modelVersion,
    };

    setEntries((prev) => [entry, ...prev].slice(0, MAX_LOG_ENTRIES));
    setIsActive(true);
    if (targets.length > 0) {
      setHighlightedComponents(targets);
    }

    if (timerRef.current) clearTimeout(timerRef.current);
    timerRef.current = setTimeout(() => {
      setIsActive(false);
      setHighlightedComponents([]);
    }, AUTO_IDLE_MS);
  }, []);

  const dismissPresence = useCallback(() => {
    if (timerRef.current) clearTimeout(timerRef.current);
    setIsActive(false);
    setHighlightedComponents([]);
  }, []);

  const clearLog = useCallback(() => {
    setEntries([]);
  }, []);

  useEffect(() => {
    return () => {
      if (timerRef.current) clearTimeout(timerRef.current);
    };
  }, []);

  return {
    entries,
    latestEntry: entries[0] ?? null,
    isActive,
    highlightedComponents,
    recordExternalChange,
    dismissPresence,
    clearLog,
  };
}
