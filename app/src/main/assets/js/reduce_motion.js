// reduce_motion.js — Appearance → "Reduce animations" (web/ReduceMotion, owner 2026-11-06, on by default).
// Added by the app at document start (before the site's own code) on each provider's own pages.
//
// Why a script: websites learn that the user prefers less motion from the CSS media feature
// "prefers-reduced-motion". In WebView it only follows the phone-wide animation setting (Chromium reads Android's
// animator duration scale), and androidx.webkit has no way to set it per app. Sites that run animations from their code
// ask through window.matchMedia (Lumo's moving background: measured 30x less work with this answer, the same as
// Chromium's own reduced-motion mode). So matchMedia answers "reduce" here.
//
// What it does: a query's "(prefers-reduced-motion: reduce)" and "(prefers-reduced-motion)" parts are replaced by a
// condition that is always true, "(prefers-reduced-motion: no-preference)" by one that is never true; the browser then
// evaluates the query as usual, so every other condition (width, dark mode, …) keeps its real answer and the page still
// gets a real MediaQueryList. Nothing runs later: no timers, no observers. CSS-only @media rules can't be reached by
// any script (the engine evaluates them itself); providers.md §3 says so.
(function() {
  var mark = Symbol.for('llmc.reduceMotion');
  if (window[mark] || typeof window.matchMedia !== 'function') return; // already done for this page
  Object.defineProperty(window, mark, { value: true });
  var ALWAYS = '(min-width: 0px)', NEVER = '(max-width: 0px)';
  var REDUCE = /\(\s*prefers-reduced-motion\s*:\s*reduce\s*\)/gi;
  var NO_PREFERENCE = /\(\s*prefers-reduced-motion\s*:\s*no-preference\s*\)/gi;
  var BARE = /\(\s*prefers-reduced-motion\s*\)/gi;
  // A Proxy keeps the original function's name, length and behaviour for everything else.
  window.matchMedia = new Proxy(window.matchMedia, {
    apply: function(target, self, args) {
      var query = String(args[0]);
      if (query.toLowerCase().indexOf('prefers-reduced-motion') >= 0) {
        query = query.replace(REDUCE, ALWAYS).replace(NO_PREFERENCE, NEVER).replace(BARE, ALWAYS);
      }
      return Reflect.apply(target, self, [query]);
    }
  });
})();
