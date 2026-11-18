import { defineConfig, mergeConfig } from 'vitest/config'
import viteConfig from './vite.config'

export default mergeConfig(
  viteConfig,
  defineConfig({
    test: {
      environment: 'jsdom',
      globals: true,
      include: ['tests/unit/**/*.spec.ts'],
      coverage: {
        provider: 'v8',
        reporter: ['text', 'lcov'],
        reportsDirectory: 'coverage',
        include: ['src/**/*.{ts,vue}'],
        // Regression guards set at the initial suite baseline, not aspirational targets.
        thresholds: {
          statements: 30,
          branches: 18,
          functions: 24,
          lines: 30,
        },
      },
    },
  }),
)
