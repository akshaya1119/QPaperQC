/**
 * How many jumbled copies a rule gives before the original order comes back. Each copy re-applies
 * the rule to the previous copy, so copy k is the rule applied k times; the original returns after
 * the rule's "order" — the least common multiple of its cycle lengths. E.g. pages 3,2,1 swap the 1st
 * and 3rd (a 2-cycle): copy 2 is the original again. Page, question and option rules repeat together
 * only when all three are back at the start: the least common multiple of their orders.
 */

/** The rule as the backend builds it: the listed values first, then the rest in their normal order. */
function permutation<T>(selection: T[], universe: T[]): T[] {
  const listed = new Set(selection);
  return [...selection, ...universe.filter((v) => !listed.has(v))];
}

function gcd(a: number, b: number): number {
  return b === 0 ? a : gcd(b, a % b);
}

export function lcm(a: number, b: number): number {
  return (a / gcd(a, b)) * b;
}

/** Copies until the original order returns (1 = the rule changes nothing). Null if the rule doesn't fit the universe. */
export function ruleOrder<T>(selection: T[], universe: T[]): number | null {
  if (selection.length === 0 || selection.some((v) => !universe.includes(v)) || new Set(selection).size !== selection.length) {
    return null;
  }
  const perm = permutation(selection, universe);
  const next = perm.map((v) => universe.indexOf(v)); // position i takes what was at next[i]
  const seen = new Array(universe.length).fill(false);
  let order = 1;
  for (let start = 0; start < universe.length; start++) {
    if (seen[start]) continue;
    let length = 0;
    for (let i = start; !seen[i]; i = next[i]) {
      seen[i] = true;
      length++;
    }
    order = lcm(order, length);
  }
  return order;
}

export function range(count: number): number[] {
  return Array.from({ length: Math.max(0, count) }, (_, i) => i + 1);
}

export function letters(count: number): string[] {
  return Array.from({ length: Math.max(0, count) }, (_, i) => String.fromCharCode(65 + i));
}
