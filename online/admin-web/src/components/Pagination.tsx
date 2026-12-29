export function Pagination({
  offset,
  limit,
  total,
  onChange,
}: {
  offset: number
  limit: number
  total: number
  onChange: (offset: number) => void
}) {
  if (total <= limit && offset === 0) return null
  return (
    <div className="paginacao">
      <button type="button" disabled={offset === 0} onClick={() => onChange(Math.max(0, offset - limit))}>
        Anterior
      </button>
      <span>
        {total === 0 ? '0' : `${offset + 1}–${Math.min(offset + limit, total)}`} de {total}
      </span>
      <button type="button" disabled={offset + limit >= total} onClick={() => onChange(offset + limit)}>
        Próxima
      </button>
    </div>
  )
}
