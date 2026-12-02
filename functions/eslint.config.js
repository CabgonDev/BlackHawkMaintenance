module.exports = [{
  ignores: ["node_modules/**"],
}, {
  files: ["**/*.js"],
  languageOptions: { ecmaVersion: 2022, sourceType: "commonjs" },
  rules: {
    "no-eval": "error",
    "no-implied-eval": "error",
    "no-new-func": "error",
    "no-debugger": "error",
    "no-dupe-keys": "error",
    "no-unreachable": "error",
    "valid-typeof": "error",
  },
}];
