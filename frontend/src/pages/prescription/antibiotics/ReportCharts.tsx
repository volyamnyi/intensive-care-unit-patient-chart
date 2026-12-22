import { Pie, PieChart } from 'recharts';
import { ChartContainer, ChartTooltip } from '@/components/ui/chart';
import { metrics, type Report } from './report';

function Distribution({ totals, metric }: { totals: Report['totals']; metric: keyof typeof metrics }) {
  const data = totals.map((item, index) => ({
    name: item.name, value: item[metric], fill: 'hsl(' + ((index * 137.5 + 174) % 360) + ' 60% 43%)',
  })).filter(item => item.value > 0);
  const total = data.reduce((sum, d) => sum + d.value, 0);
  const percent = new Intl.NumberFormat('uk-UA', { style: 'percent', maximumFractionDigits: 1 });
  return (
    <section className="min-w-0 rounded-xl border bg-card p-4">
      <h3 className="font-semibold">{metrics[metric]}</h3>
      {!total ? <p className="mt-4 text-sm text-muted-foreground">
        {metric === 'given' ? 'Немає підтверджених введень' : 'Немає призначень за період'}
      </p> : <>
        <div className="relative">
          <ChartContainer config={{ value: { label: metrics[metric] } }} className="h-44 w-full">
            <PieChart>
              <Pie data={data} dataKey="value" nameKey="name" innerRadius="62%" outerRadius="92%"
                isAnimationActive={false} stroke="var(--card)" />
              <ChartTooltip formatter={value => String(value) + ' · ' + percent.format(Number(value) / total)} />
            </PieChart>
          </ChartContainer>
          <strong className="pointer-events-none absolute inset-0 grid place-items-center text-2xl">{total}</strong>
        </div>
        <ul className="space-y-2 text-sm">
          {data.map(d => <li key={d.name} className="flex items-baseline gap-2">
            <span className="size-2.5 shrink-0 rounded-full" style={{ background: d.fill }} />
            <span className="min-w-0 flex-1 [overflow-wrap:anywhere]">{d.name}</span>
            <span className="whitespace-nowrap tabular-nums">{d.value} · {percent.format(d.value / total)}</span>
          </li>)}
        </ul>
      </>}
    </section>
  );
}

export function ReportCharts({ totals }: Pick<Report, 'totals'>) {
  return <div className="grid gap-3 sm:grid-cols-2 2xl:grid-cols-4">
    {(Object.keys(metrics) as (keyof typeof metrics)[]).map(metric =>
      <Distribution key={metric} metric={metric} totals={totals} />)}
  </div>;
}
