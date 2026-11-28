/**
 * A committed card belongs to the next release (TES-390). A YouTrack on-change rule for
 * project TES, in the same workflow as triage-gate.js. This file is the source; the rule
 * runs on the board once it is pasted there.
 *
 * When a product card (one with a Service) enters Next or Develop, its Goal becomes
 * "Next release". A card pulled from the "Later" cards in Options is committed from that
 * moment, so nobody has to remember to change the field. Process cards have no Goal.
 */
const entities = require('@jetbrains/youtrack-scripting-api/entities');

exports.rule = entities.Issue.onChange({
  title: 'A product card that enters Next or Develop gets the goal Next release',
  guard: (ctx) => {
    const fields = ctx.issue.fields;
    return fields.becomes(ctx.Stage, ctx.Stage.Next) || fields.becomes(ctx.Stage, ctx.Stage.Develop);
  },
  action: (ctx) => {
    const fields = ctx.issue.fields;
    if (!fields.Service) return;
    if (!fields.Goal || fields.Goal.name !== ctx.Goal.NextRelease.name) {
      fields.Goal = ctx.Goal.NextRelease;
    }
  },
  requirements: {
    Stage: { type: entities.State.fieldType, Next: {}, Develop: {} },
    Service: { type: entities.EnumField.fieldType },
    Goal: { type: entities.EnumField.fieldType, NextRelease: { name: 'Next release' } }
  }
});
