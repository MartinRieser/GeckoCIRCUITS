export default {
  testRunner: 'vitest',
  mutate: [
    'src/properties/valueStep.ts',
    'src/simulation/viewWindow.ts',
    'src/simulation/simSteps.ts',
  ],
  testFiles: [
    'test/valueStep.test.ts',
    'test/viewWindow.test.ts',
    'test/simSteps.test.ts',
  ],
  coverageAnalysis: 'perTest',
  concurrency: 6,
  timeoutMS: 15000,
  reporters: ['clear-text', 'progress', 'html', 'json'],
  htmlReporter: { fileName: 'reports/mutation/index.html' },
  jsonReporter: { fileName: 'reports/mutation/mutation.json' },
  thresholds: { high: 80, low: 60, break: 70 },
};
