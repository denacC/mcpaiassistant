import js from '@eslint/js'
import globals from 'globals'
import reactHooks from 'eslint-plugin-react-hooks'
import reactRefresh from 'eslint-plugin-react-refresh'
import { defineConfig, globalIgnores } from 'eslint/config'
export default defineConfig([
  globalIgnores(['dist']),
  { files: ['**/*.{js,jsx}'], extends: [js.configs.recommended], languageOptions: { ecmaVersion: 'latest', sourceType: 'module', globals: { ...globals.browser, ...globals.node }, parserOptions: { ecmaFeatures: { jsx: true } } }, rules: { 'no-empty': ['error', { allowEmptyCatch: true }], 'no-unused-vars': ['error', { varsIgnorePattern: '^[A-Z_]', argsIgnorePattern: '^_' }] } },
  { files: ['src/**/*.{js,jsx}'], extends: [reactHooks.configs.flat.recommended, reactRefresh.configs.vite] },
  { files: ['src/features/*.jsx', 'src/components/*.jsx'], rules: { 'react-refresh/only-export-components': 'off' } },
])
