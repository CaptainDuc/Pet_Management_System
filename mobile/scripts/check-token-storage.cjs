// Keep the documented mobile entry point on the shared, dependency-free session checks.
import('../../scripts/check-remember-login.mjs').catch(error => {
  console.error(error);
  process.exitCode = 1;
});
