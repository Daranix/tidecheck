import type { TypedSchema, TypedSchemaError } from 'vee-validate'
import type { z } from 'zod'

function formatIssuePath(path: PropertyKey[]): string {
  if (path.length === 0) return ''
  return path.reduce<string>((acc, segment) => {
    if (typeof segment === 'number') {
      return `${acc}[${segment}]`
    }
    const key = String(segment)
    return acc ? `${acc}.${key}` : key
  }, '')
}

/**
 * Bridges Zod v4 schemas directly to vee-validate's TypedSchema contract without
 * requiring @vee-validate/zod (which targets Zod v3 internals).
 */
export function toZodTypedSchema<TSchema extends z.ZodType>(
  schema: TSchema,
): TypedSchema<z.input<TSchema>, z.output<TSchema>> {
  return {
    __type: 'VVTypedSchema',
    async parse(values) {
      const result = await schema.safeParseAsync(values)
      if (result.success) {
        return {
          value: result.data,
          errors: [],
        }
      }

      const grouped = new Map<string, string[]>()
      for (const issue of result.error.issues) {
        const path = formatIssuePath(issue.path)
        const existing = grouped.get(path)
        if (existing) {
          existing.push(issue.message)
        } else {
          grouped.set(path, [issue.message])
        }
      }

      const errors: TypedSchemaError[] = Array.from(grouped.entries()).map(([path, messages]) => ({
        path: path || undefined,
        errors: messages,
      }))

      return { errors }
    },
  }
}

/** Moves focus to the first invalid control after a failed form submission. */
export function focusFirstInvalidField(
  formElement: HTMLFormElement | null,
  errors: Record<string, string | undefined>,
): void {
  if (!formElement) return
  const firstInvalidKey = Object.keys(errors).find((key) => Boolean(errors[key]))
  if (firstInvalidKey) {
    const byName = formElement.querySelector<HTMLElement>(
      `[name="${CSS.escape(firstInvalidKey)}"], #${CSS.escape(firstInvalidKey)}`,
    )
    if (byName) {
      byName.focus()
      return
    }
  }
  const byAria = formElement.querySelector<HTMLElement>('[aria-invalid="true"]')
  byAria?.focus()
}
