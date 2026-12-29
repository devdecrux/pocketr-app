<script setup lang="ts">
/**
 * The 1-31 rollover day field shared by Settings and the household settings: a number
 * stepper. With `helpText` it has the help hint (tooltip next to a pointer, popover on touch
 * screens) and a screen-reader description; without it, `helpId` names the text the card shows. Each
 * card passes its own wording and the layout slots of its field.
 */
import FieldHelpHint from '@/components/fields/FieldHelpHint.vue'

withDefaults(
  defineProps<{
    label: string
    helpText?: string
    helpLabel?: string
    /** Id of the element with the help text; the input points `aria-describedby` at it. */
    helpId: string
    error?: string
    disabled?: boolean
    /** `UFormField` slot classes of the card the field sits in. */
    fieldUi: Record<string, string>
  }>(),
  {
    helpText: undefined,
    helpLabel: undefined,
    error: undefined,
    disabled: false,
  },
)

const rolloverDay = defineModel<number | null>({ required: true })
</script>

<template>
  <UFormField
    name="rolloverDay"
    :label="label"
    :error="error || undefined"
    :ui="fieldUi"
    class="min-w-0"
  >
    <template v-if="helpText" #hint>
      <FieldHelpHint :text="helpText" :label="helpLabel ?? label" />
    </template>
    <UInputNumber
      v-model="rolloverDay"
      :min="1"
      :max="31"
      :step="1"
      color="neutral"
      class="w-full"
      :aria-describedby="helpId"
      :disabled="disabled"
    />
    <p v-if="helpText" :id="helpId" class="sr-only">{{ helpText }}</p>
  </UFormField>
</template>
