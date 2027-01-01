import { useEffect, useState, useCallback } from 'react'
import { useParams } from 'react-router-dom'
import { formatDay, plusDays } from '@/components/prescription/prescriptionDateMeta'
import { Loader2, X, RefreshCw, Download, Printer } from 'lucide-react'
import { toast } from 'sonner'
import { Button } from '@/components/ui/button'
import { Alert, AlertAction, AlertTitle, AlertDescription } from '@/components/ui/alert'
import { Separator } from '@/components/ui/separator'

import { prescriptionApi, vitalSignApi } from '../../api/medication';
import { printPdfBlob } from '../../lib/printPdf'
import { useAuth } from '../../services/AuthContext'
import InteractionAlert from '../../components/prescription/InteractionAlert'
import InteractionAlertOverlay from '../../components/prescription/InteractionAlertOverlay'
import PrescriptionGrid, { type GridProps } from '../../components/prescription/PrescriptionGrid'
import RouteReview from '../../components/prescription/RouteReview'
import VitalSignGrid from '../../components/prescription/VitalSignGrid'
import ClosePrescriptionDialog from '../../components/prescription/ClosePrescriptionDialog'
import ObjectHistorySection from '../../components/common/ObjectHistorySection'
import { HandoverStrip } from '../../components/handover/HandoverStrip'
import { getErrorMessage } from '../../utils/errorMessage'
import type { PrescriptionList, PrescriptionItem } from '../../types/medication';

export default function PrescriptionDetailPage() {
  const { id } = useParams<{ id: string }>()
  const { user } = useAuth()
  // Drop drafts and in-flight results when switching sheets or users.
  return <PrescriptionDetail key={`${id}:${user?.id}:${user?.role}`} id={id} />
}

export function PrescriptionDetail({ id, archivePatientId, archiveAction }: { id?: string; archivePatientId?: number; archiveAction?: React.ReactNode }) {
  const archive = archivePatientId !== undefined
  useEffect(() => { document.title = 'Призначення — Деталі' }, [])
  const { user, hasPermission } = useAuth()
  const isNurseUser = user?.role === 'NURSE'
  // The handover module is doctor/head-of-department/administrator only; nurses never see the strip.
  const canSeeHandover = user?.role === 'DOCTOR' || user?.role === 'HEAD_OF_DEPARTMENT'
    || user?.role === 'ADMINISTRATOR'

  const [prescription, setPrescription] = useState<PrescriptionList | null>(null)
  const [items, setItems] = useState<PrescriptionItem[]>([])
  const [interactions, setInteractions] = useState<import('../../types/medication').PrescriptionInteractionsResponse | null>(null)
  const [vitalDays, setVitalDays] = useState<{ id: string; dayDate: string; entries: import('../../types/medication').VitalSignEntry[] }[]>([])
  const [loading, setLoading] = useState(false)
  const [vitalLoading, setVitalLoading] = useState(false)
  const [closing, setClosing] = useState(false)
  const [closeDialogOpen, setCloseDialogOpen] = useState(false)
  const [pdfBusy, setPdfBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const isFinished = archive || prescription?.status === 'Finished'

  const loadItems = useCallback(async (listId: string) => {
    try {
      const res = await prescriptionApi.getItems(listId)
      setItems(res.data)
    } catch (err) {
      setError(getErrorMessage(err, 'Не вдалося завантажити препарати'))
    }
  }, [])

  // Interaction warnings are non-blocking: a fetch failure never hides the grid.
  const loadInteractions = useCallback(async (listId: string) => {
    try {
      const res = await prescriptionApi.getInteractions(listId)
      setInteractions(res.data)
    } catch { /* non-blocking */ }
  }, [])

  const mayEnterVitals = !archive && isNurseUser && hasPermission('VITALS_ENTER')
  const [vitalReadOnly, setVitalReadOnly] = useState(false)
  const canEditVitals = mayEnterVitals && !!prescription && !isFinished && !vitalReadOnly
  const [vitalError, setVitalError] = useState(false)
  const loadVitalGrid = useCallback(async (listId: string, provision = false) => {
    setVitalError(false)
    try {
      setVitalLoading(true)
      const res = await vitalSignApi.getGrid(listId, provision)
      if (provision) setVitalReadOnly('readOnly' in res && res.readOnly === true)
      setVitalDays(res.data)
    } catch {
      setVitalDays([])
      setVitalError(true)
    } finally {
      setVitalLoading(false)
    }
  }, [])

  useEffect(() => {
    if (!id) return
    setLoading(true)
    setError(null)
    prescriptionApi.getById(id)
      .then((res) => {
        if (archivePatientId !== undefined &&
            (res.data.patientId !== archivePatientId || res.data.status !== 'Finished')) {
          setError('Листок не відповідає вибраному архіву. Оновіть список.')
          return
        }
        setPrescription(res.data)
        void loadItems(res.data.id)
        void loadInteractions(res.data.id)
        void loadVitalGrid(res.data.id, mayEnterVitals && res.data.status !== 'Finished')
      })
      .catch((err) => setError(getErrorMessage(err, 'Не вдалося завантажити листок призначень')))
      .finally(() => setLoading(false))
  }, [id, archivePatientId, loadItems, loadInteractions, loadVitalGrid, mayEnterVitals])

  // Any mutation of the planned set changes the interaction warnings — refetch both.
  const reloadAfterMutation = useCallback(async (listId: string) => {
    await loadItems(listId)
    await loadInteractions(listId)
  }, [loadItems, loadInteractions])

  const handlePlan = async (dayPartId: string, dose: string) => {
    setError(null)
    try {
      await prescriptionApi.planDose(dayPartId, dose)
      if (id) await reloadAfterMutation(id)
    } catch (err) {
      setError(getErrorMessage(err, 'Не вдалося запланувати дозу'))
    }
  }

  const handleCancelMedication = async (dayPartId: string) => {
    try {
      await prescriptionApi.cancelMedication(dayPartId)
      if (id) await reloadAfterMutation(id)
      toast.success('Препарат відмінено')
    } catch (err) {
      toast.error(getErrorMessage(err, 'Не вдалося відмінити препарат'))
    }
  }

  const handleRestoreToPlanned = async (dayPartId: string) => {
    try {
      await prescriptionApi.restoreToPlanned(dayPartId)
      if (id) await reloadAfterMutation(id)
      toast.success('Повернуто у Заплановано')
    } catch (err) {
      toast.error(getErrorMessage(err, 'Не вдалося повернути у заплановані'))
    }
  }

  const handleAddItem = async (data: { medicineName: string; medicineMethod: string; regime?: string; medicineAtcCode?: string | null }) => {
    if (!id) return
    setError(null)
    try {
      await prescriptionApi.addItem(id, data)
      await reloadAfterMutation(id)
    } catch (err) {
      setError(getErrorMessage(err, 'Не вдалося додати препарат'))
    }
  }

  const handleRemoveItem = async (itemId: string) => {
    setError(null)
    try {
      await prescriptionApi.removeItem(itemId)
      const item = items.find(i => i.id === itemId)
      if (item && id) await reloadAfterMutation(id)
    } catch (err) {
      setError(getErrorMessage(err, 'Не вдалося видалити препарат'))
    }
  }

  const handleAddDay = async (itemId: string, count: number, expectedEnd: string) => {
    if (!id) return
    try {
      const { data } = await prescriptionApi.addItemDay(itemId, { count, expectedEnd })
      setItems(current => current.map(item => item.id === itemId ? data : item))
      await reloadAfterMutation(id)
      const first = formatDay(plusDays(expectedEnd, 1))
      const range = count === 1 ? first : `${first} — ${formatDay(plusDays(expectedEnd, count))}`
      toast.success(`${data.medicineName} · Додано ${range}. Дози не заплановано.`)
      return true
    } catch (err) {
      toast.error(getErrorMessage(err, 'Не вдалося додати день'))
      await reloadAfterMutation(id)
      return false
    }
  }

  const handleCancelAssignment = async (dayPartId: string) => {
    try {
      await prescriptionApi.cancelAssignment(dayPartId)
      if (id) await reloadAfterMutation(id)
      toast.success('Призначення відмінено')
    } catch (err) {
      toast.error(getErrorMessage(err, 'Не вдалося відмінити призначення'))
    }
  }

  const handleRemoveDay = async (itemId: string, dayId: string) => {
    if (!id) return
    try {
      await prescriptionApi.removeItemDay(itemId, dayId)
      await reloadAfterMutation(id)
      toast.success('День видалено')
    } catch (err) {
      toast.error(getErrorMessage(err, 'Не вдалося видалити день'))
    }
  }

  const handleCellUpdate = async (dayId: string, period: string, paramKey: string, value: string) => {
    if (!id || !canEditVitals) return
    await vitalSignApi.updateCell(dayId, period, {
      [paramKey]: paramKey === 'stool' ? value : Number(value),
    })
    await loadVitalGrid(id)
  }

  const handleExecute: GridProps['onExecute'] = async (
    dayPartId, actualDose, secondPersonLogin, secondPersonPassword, administeredAt, dispensedAt,
  ) => {
    setError(null)
    try {
      await prescriptionApi.executeDose(dayPartId, {
        actualDose,
        // #467: the witness credentials are sent only when they were actually
        // collected. For a medicine category that does not need a second nurse
        // the server ignores them, and omitting them keeps the request honest.
        ...(secondPersonLogin.trim() ? { secondPersonLogin, secondPersonPassword } : {}),
        administeredAt,
        dispensedAt,
      })
      if (id) await reloadAfterMutation(id)
    } catch (err) {
      throw err
    }
  }

  // Actual-time correction (#444/#446): a dedicated permission, a mandatory
  // reason and an optimistic lock on the server.
  const canCorrectActualTime = !archive && hasPermission('PRESCRIPTION_ACTUAL_TIME_EDIT')

  const handleActualTimeUpdated = async () => {
    if (id) await reloadAfterMutation(id)
  }

  const handleClose = async () => {
    if (!id) return
    setClosing(true)
    setError(null)
    try {
      const res = await prescriptionApi.close(id)
      setPrescription(res.data)
      setCloseDialogOpen(false)
    } catch (err) {
      setError(getErrorMessage(err, 'Не вдалося закрити листок'))
    } finally {
      setClosing(false)
    }
  }

  const handlePdf = async (action: 'download' | 'print') => {
    if (!id || pdfBusy) return
    setPdfBusy(true)
    try {
      const res = await prescriptionApi.generatePdfDocument(id)
      if (res.status === 204) {
        toast.info('Немає призначень для друку')
        return
      }
      if (action === 'print') {
        await printPdfBlob(res.data)
        toast.success('PDF надіслано на друк')
      } else {
        const url = window.URL.createObjectURL(res.data)
        const a = document.createElement('a')
        try {
          a.href = url
          a.download = `prescription-${id}.pdf`
          document.body.appendChild(a)
          a.click()
        } finally {
          a.remove()
          window.URL.revokeObjectURL(url)
        }
        toast.success('PDF завантажено')
      }
    } catch (err) {
      toast.error(getErrorMessage(err, action === 'print' ? 'Не вдалося надрукувати PDF' : 'Не вдалося завантажити PDF'))
    } finally {
      setPdfBusy(false)
    }
  }

  if (loading && !prescription) return <Loader2 className="mx-auto mt-4 size-6 animate-spin text-primary" />
  if (!prescription) return <Alert>{error || 'Листок призначень не знайдено'}</Alert>

  return (
    <div>
      <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="font-rubik text-2xl font-extrabold text-foreground" tabIndex={-1}>
            {prescription.documentName}
          </h1>
          <p className="mt-0.5 text-sm text-muted-foreground">
            Пацієнт ID: {prescription.patientId} · Статус: {prescription.status === 'Finished' ? 'Закрито' : 'Відкрито'}
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          {archive && archiveAction}
          <Button variant="outline" size="sm" onClick={() => handlePdf('download')} disabled={pdfBusy}>
            <Download />
            Завантажити PDF
          </Button>
          <Button variant="outline" size="sm" onClick={() => handlePdf('print')} disabled={pdfBusy}>
            <Printer />
            Друкувати PDF
          </Button>
          {!isNurseUser && !isFinished && (
            <Button variant="secondary" onClick={() => setCloseDialogOpen(true)}>
              <X />
              Закрити листок
            </Button>
          )}
        </div>
      </div>

      {error && (
        <Alert variant="destructive" className="mb-2">
          {error}
          {/(modified|conflict|version|змінено|конфлікт|edited)/i.test(error) && (
            <AlertAction>
              <Button variant="ghost" size="xs" onClick={() => window.location.reload()}>
                <RefreshCw />
                Оновити сторінку
              </Button>
            </AlertAction>
          )}
        </Alert>
      )}

      {interactions?.missingAtc?.present && (
        <Alert variant="warning" className="mb-2">
          <AlertTitle>Не вдалося перевірити взаємодії частини препаратів</AlertTitle>
          <AlertDescription>
            Немає ATC-коду: {interactions.missingAtc.names.join(', ')}.
            Попередження про взаємодії може бути неповним.
          </AlertDescription>
        </Alert>
      )}

      <InteractionAlert interactions={interactions} listId={id} />

      {!archive && id && canSeeHandover && <HandoverStrip listId={id} />}

      <InteractionAlertOverlay interactions={interactions} />

      <RouteReview items={items} finished={isFinished}
        onConfirm={id && !isFinished && (user?.role === 'DOCTOR' || user?.role === 'HEAD_OF_DEPARTMENT')
          && hasPermission('PRESCRIPTION_CREATE') && hasPermission('MODULE_MEDICATION_ACCESS')
          ? async (itemId, method) => {
            await prescriptionApi.confirmRoute(itemId, method)
            await loadItems(id)
          } : undefined} />
      <PrescriptionGrid
        items={items}
        canEdit={!isFinished}
        isDoctor={!isNurseUser}
        isNurse={isNurseUser}
        onPlan={handlePlan}
        onCancelMedication={handleCancelMedication}
        onRestoreToPlanned={handleRestoreToPlanned}
        onCancelAssignment={handleCancelAssignment}
        onAddDay={isNurseUser ? undefined : handleAddDay}
        onRemoveDay={isNurseUser ? undefined : handleRemoveDay}
        onExecute={!archive && isNurseUser ? handleExecute : undefined}
        onAddItem={isNurseUser ? async () => {} : handleAddItem}
        onRemoveItem={isNurseUser ? async () => {} : handleRemoveItem}
        onSearchMedicine={(keyword, signal) => prescriptionApi.getMedicineCatalog(keyword, signal).then(r => r.data)}
        loading={loading}
        interactions={interactions}
        canCorrectActualTime={canCorrectActualTime}
        onActualTimeUpdated={handleActualTimeUpdated}
      />

      <Separator className="my-3" />
      <h2 className="font-rubik text-lg font-semibold mb-1.5">Життєві показники</h2>
      {vitalError ? (
        <p role="alert">Не вдалося завантажити показники. Відкрийте листок повторно.</p>
      ) : (
        <VitalSignGrid
          key={String(canEditVitals)}
          days={vitalDays}
          canEdit={canEditVitals}
          onCellUpdate={handleCellUpdate}
          loading={vitalLoading}
        />
      )}

      {!isNurseUser && (
        <ClosePrescriptionDialog
          open={closeDialogOpen}
          onClose={() => setCloseDialogOpen(false)}
          onConfirm={handleClose}
          allCompleted={false}
          closing={closing}
        />
      )}

      {id && (
        <>
          <Separator className="my-3" />
          <ObjectHistorySection entityType="PrescriptionList" entityId={id} title="Історія змін листка" />
        </>
      )}
    </div>
  )
}
