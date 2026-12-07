import test from 'node:test';
import assert from 'node:assert/strict';
import { recipeQuantity } from './recipe-units.js';
import { cookingPrompt, normalizeCookingFields, generateValidatedChecklist } from './checklist-steps.js';

const plan = (name, amount) => ({ ingredients: [{ name, amount, is_in_inventory: true }],
  steps: [`Cook with ${name}.`], step_ingredients: [[name]] });
const covered = (name, amount, used = amount) => normalizeCookingFields(plan(name, amount), [], [{ name, qty_used: used }]);

test('oil retains valid ml, tbsp and tsp labels instead of forcing everything into ml', () => {
  for (const amount of ['1 tbsp', '2 tsp', '15 ml', '0.5 L', '15 g']) {
    assert.equal(covered('Cooking Oil', amount).ingredients[0].amount, amount);
  }
  assert.match(cookingPrompt, /1 tbsp = 15 ml/);
  assert.match(cookingPrompt, /1 tsp = 5 ml/);
});

test('metric spoons compare correctly with liquid inventory quantities', () => {
  assert.deepEqual(recipeQuantity('1 tbsp'), recipeQuantity('15 ml'));
  assert.deepEqual(recipeQuantity('3 tsp'), recipeQuantity('1 tablespoon'));
  assert.deepEqual(recipeQuantity('0.5 L'), recipeQuantity('500 millilitres'));
  assert.equal(covered('Cooking Oil', '1 tbsp', '15 ml (Fully Covered)').ingredients[0].amount, '1 tbsp');
  assert.throws(() => covered('Cooking Oil', '1 tbsp', '20 ml'), /smaller/);
});

test('reported bulk noodle piece counts are rejected in the plan and in covered checklist quantities', () => {
  assert.equal(covered('Wheat Noodles', '200 g').ingredients[0].amount, '200 g');
  assert.throws(() => covered('Wheat Noodles', '200 pcs'), /appropriate recipe unit/);
  assert.throws(() => covered('Wheat Noodles', '200 g', '200 pcs (Fully Covered)'), /Inconsistent.*units/);
  assert.throws(() => normalizeCookingFields(plan('Noodles', '200g'),
    [{ name: 'Noodles', missing_qty: '200 pcs' }], []), /Inconsistent.*units/);
});

test('ingredient-aware checks preserve counts for whole foods and reject counts for bulk food or liquids', () => {
  for (const [name, amount] of [['Eggs', '2 pcs'], ['Eggs', '100g'], ['Garlic', '2 cloves'], ['Spring Onions', '2 stalks'],
    ['Rice Paper', '4 sheets'], ['Pasta Sauce', '1 bottle'], ['Milk', '200g'], ['Beef Meatballs', '6 pcs']]) {
    assert.equal(covered(name, amount).ingredients[0].amount, amount);
  }
  for (const name of ['Rice', 'Plain Flour', 'Beef', 'Cooking Oil', 'Extra Virgin Olive Oil', 'Water', 'Dark Soy Sauce', 'Full Cream Milk', 'Noodles (面条)']) {
    assert.throws(() => covered(name, '200 pcs'), /appropriate recipe unit/);
  }
  assert.throws(() => covered('Whole Eggs', '200 ml'), /appropriate recipe unit/);
});

test('exact mass and count conversions are accepted without rewriting labels or checklist rows', () => {
  for (const [name, amount, used] of [['Beef', '0.3 kg', '300 grams'], ['Eggs', '1 dozen', '12 pieces']]) {
    const rows = [{ name, qty_used: used }];
    assert.equal(normalizeCookingFields(plan(name, amount), [], rows).ingredients[0].amount, amount);
    assert.deepEqual(rows, [{ name, qty_used: used }]);
  }
});

test('container sizes and mass-to-volume densities are never invented', () => {
  for (const [name, amount, used] of [['Wheat Noodles', '200 g', '1 pack'], ['Water', '200 ml', '1 bottle'],
    ['Flour', '200g', '1 cup'], ['Beef', '300g', '2 pcs'], ['Cooking Oil', '15 ml', '15g']]) {
    assert.throws(() => covered(name, amount, used), /Inconsistent.*units/);
  }
});

test('unitless, unknown and malformed amounts are rejected rather than accepted by a numeric prefix', () => {
  for (const amount of ['200', '200 unknown', '200g or 200 pcs', '0 g', '2e3 g', '1/2 cup', '200g junk']) {
    assert.equal(recipeQuantity(amount), null);
    assert.throws(() => covered('Noodles', amount), /Invalid recipe ingredient or amount/);
  }
});

test('a wrong ingredient unit uses only the existing bounded correction attempt', async () => {
  let calls = 0;
  const result = await generateValidatedChecklist(async correction => {
    calls++;
    if (calls === 1) return { ...plan('Wheat Noodles', '200 pcs'), used: '200 pcs' };
    assert.match(correction, /appropriate recipe unit/);
    return { ...plan('Wheat Noodles', '200g'), used: '200g' };
  }, raw => covered('Wheat Noodles', raw.ingredients[0].amount, raw.used));
  assert.equal(calls, 2);
  assert.equal(result.ingredients[0].amount, '200g');
  calls = 0;
  await assert.rejects(generateValidatedChecklist(async () => { calls++; return {}; },
    () => covered('Noodles', '200 pcs')), error => error.code === 'CHECKLIST_RESPONSE_INVALID');
  assert.equal(calls, 2);
});
