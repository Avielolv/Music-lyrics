import { fireEvent, render, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { TranscodeBanner } from '../TranscodeBanner'

describe('TranscodeBanner', () => {
  it('muestra la etapa, el porcentaje y permite cancelar', () => {
    const onCancel = vi.fn()
    render(
      <TranscodeBanner
        state={{
          trackId: 't-1',
          trackTitle: 'Canción sin soporte.wma',
          stage: 'transcoding',
          ratio: 0.64,
        }}
        onCancel={onCancel}
      />,
    )

    expect(screen.getByText('Canción sin soporte.wma')).toBeInTheDocument()
    expect(screen.getByText('Decodificando audio…')).toBeInTheDocument()
    expect(screen.getByText('64%')).toBeInTheDocument()
    expect(screen.getByRole('progressbar')).toHaveAttribute('aria-valuenow', '64')

    fireEvent.click(screen.getByRole('button', { name: 'Cancelar' }))
    expect(onCancel).toHaveBeenCalledTimes(1)
  })
})
