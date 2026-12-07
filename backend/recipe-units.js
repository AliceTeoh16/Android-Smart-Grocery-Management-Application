// Recipe validation only. These conversions never write or deduct inventory quantities.
const units = new Map();
const add = (names, scale, unit) => names.split(' ').forEach(name => units.set(name, { scale, unit }));
add('mg milligram milligrams', 0.001, 'g');
add('g gram grams', 1, 'g');
add('kg kilogram kilograms', 1000, 'g');
add('ml milliliter milliliters millilitre millilitres', 1, 'ml');
add('l liter liters litre litres', 1000, 'ml');
// Explicit metric cooking spoon sizes, also stated in the recipe prompt.
add('tbsp tablespoon tablespoons', 15, 'ml');
add('tsp teaspoon teaspoons', 5, 'ml');
add('pc pcs piece pieces', 1, 'pcs');
add('dozen', 12, 'pcs');
// Cup and container sizes are not known: compare only like units, never guess a volume or weight.
for (const [singular, plural] of [['cup', 'cups'], ['pack', 'packs'], ['bottle', 'bottles'],
  ['carton', 'cartons'], ['can', 'cans'], ['bag', 'bags'], ['box', 'boxes'], ['bunch', 'bunches'],
  ['pair', 'pairs'], ['clove', 'cloves'], ['slice', 'slices'], ['stalk', 'stalks'], ['sheet', 'sheets'], ['block', 'blocks']]) {
  add(`${singular} ${plural}`, 1, plural);
}

export function recipeQuantity(value) {
  const match = String(value).trim().match(/^(\d+(?:\.\d+)?)\s*([a-z]+)(?:\s*\(Fully Covered\))?$/i);
  if (!match) return null;
  const conversion = units.get(match[2].toLowerCase());
  const amount = Number(match[1]) * (conversion?.scale || 0);
  return conversion && Number.isFinite(amount) && amount > 0 ? { amount, unit: conversion.unit } : null;
}

export function validateRecipeUnit(name, foodName, quantity) {
  // Check unambiguous bulk names; rice paper, pasta sauce and meatballs remain distinct foods.
  const bulk = /\b(noodles?|spaghetti|macaroni|pasta|vermicelli|rice|flour|sugar|salt)$/.test(foodName);
  const meat = /^(?:(?:fresh|raw|lean|boneless|minced|ground|diced|sliced)\s+)*(?:beef|pork|lamb|mutton|meat)$/.test(foodName);
  const liquid = /\b(water|milk|oil|soy sauce|fish sauce|vinegar|broth|stock)$/.test(foodName);
  const wholeEggs = /^(?:(?:whole|large|medium|small|chicken|duck|quail)\s+)*eggs?$/.test(foodName);
  // Weighed milk/oil and weighed whole eggs are valid in baking; do not impose one unit per food.
  if (((bulk || meat || liquid) && !['g', 'ml', 'cups'].includes(quantity.unit)) ||
      (wholeEggs && !['g', 'pcs'].includes(quantity.unit))) {
    throw new Error(`Use an appropriate recipe unit for ${name}, not ${quantity.unit}. Use measured amounts for bulk food or liquids and count units for whole items; keep checklist units consistent.`);
  }
}
