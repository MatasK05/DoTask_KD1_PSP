# Project-wide coding instructions

Apply these rules to all code in this repository, including the existing
Java implementation and future C# projects.

## Readability and structure

- Prioritize clear, maintainable code over clever or overly compact solutions.
- Keep methods focused on one task and classes focused on one responsibility.
- Use descriptive names and follow the project's established conventions.
- Preserve existing Lithuanian identifiers unless renaming is explicitly requested.
- Separate UI handling, business logic, and data access.
- Avoid large methods, large classes, and unnecessary architectural layers.

## SOLID and DRY

- Apply all SOLID principles pragmatically:
    - Single responsibility: separate concerns that change for different reasons.
    - Open/closed: use appropriate extension points where variation is required.
    - Liskov substitution: derived types must respect their base-type contracts.
    - Interface segregation: keep interfaces focused on what their clients need.
    - Dependency inversion: keep business logic independent of concrete UI and
      infrastructure details where this improves maintainability.
- Keep shared business rules and validation in one authoritative place.
- Extract genuinely repeated logic into focused methods or components.
- Do not combine unrelated code merely because it looks similar.
- Avoid speculative abstractions, unnecessary interfaces, and excessive layering.

## Loops and control flow

- Keep nesting shallow. Prefer guard clauses, early returns, and early continues.
- Aim for no more than two nested control-flow levels within a method.
- Treat three or more nested loops as a refactoring signal. Keep them only
  when the algorithm genuinely requires them and the result remains readable.
- Before nesting loops, check whether a dictionary/map, set, grouping, or
  precomputed lookup can express the operation more clearly and efficiently.
- Avoid repeatedly scanning the same collection inside another loop.
- Extract meaningful operations into clearly named helper methods, but do not
  merely distribute the same tangled logic across several methods.
- Prefer straightforward loops when they are clearer than LINQ or streams.
- Do not replace nested loops with equally complicated query chains.
- Preserve ordering, duplicate handling, and other behavior when changing algorithms.

## PSIP design patterns

- Implement the design patterns explicitly required by the PSIP assignment.
- Otherwise, introduce a pattern only when it solves a concrete design problem.
- Choose patterns based on responsibilities and expected variation.
- Do not add patterns solely to increase the number of patterns used.
- Keep implementations simple enough to explain during the project defense.
- Briefly explain significant pattern choices in the change summary.

## Refactoring and verification

- Inspect the existing implementation and assignment requirements before editing.
- Preserve existing functionality unless a behavior change is requested.
- Refactor in coherent steps and keep changes within the requested scope.
- Follow the idioms of each language; do not mechanically copy Java structure into C#.
- Keep comments short and useful. Explain non-obvious reasons, not obvious syntax.
- Avoid decorative comment banners and redundant documentation.
- Build affected projects and run relevant existing tests.
- Add focused tests when needed to protect behavior affected by complex refactoring.
- Report what changed, what was verified, and any remaining limitations.