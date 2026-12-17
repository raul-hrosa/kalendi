package com.rhrosa.automation.overview;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rhrosa.automation.appointments.Appointment;
import com.rhrosa.automation.appointments.AppointmentRepository;
import com.rhrosa.automation.appointments.AppointmentStatus;
import com.rhrosa.automation.appointments.AppointmentView;
import com.rhrosa.automation.common.tenant.TenantContext;
import com.rhrosa.automation.engine.Zones;
import com.rhrosa.automation.tenant.TenantRepository;

/** Indicadores do painel do psicólogo: consultas agregadas, no fuso da empresa. */
@Service
public class OverviewService {

	private static final int WEEKS_BACK = 5;
	private static final int WEEKS_AHEAD = 2;
	private static final int NEXT_SESSIONS = 4;
	private static final int PENDING_SHOWN = 5;
	private static final Duration PENDING_TTL = Duration.ofHours(48);
	private static final int ATTENDANCE_DAYS = 30;
	/** "Sem limite" para períodos abertos; o Postgres não aceita Instant.MAX. */
	private static final Instant FAR_FUTURE = Instant.parse("3000-01-01T00:00:00Z");

	/** Sessão de verdade: pedido pendente, recusado, cancelado ou expirado não conta. */
	private static final Set<AppointmentStatus> NOT_LIVE = EnumSet.of(AppointmentStatus.PENDING,
			AppointmentStatus.CANCELLED, AppointmentStatus.DECLINED, AppointmentStatus.EXPIRED);
	private static final Set<AppointmentStatus> LIVE = EnumSet.complementOf(EnumSet.copyOf(NOT_LIVE));

	private final AppointmentRepository appointments;
	private final TenantRepository tenants;

	OverviewService(AppointmentRepository appointments, TenantRepository tenants) {
		this.appointments = appointments;
		this.tenants = tenants;
	}

	@Transactional
	public OverviewView overview() {
		ZoneId zone = ZoneId.of(tenants.findById(TenantContext.required()).orElseThrow().getTimezone());
		Instant now = Instant.now();
		// pedido sem resposta que já passou da hora deixa de contar como pendente
		appointments.expirePending(now, PENDING_TTL);

		LocalDate today = Zones.localDate(now, zone);
		LocalDate thisMonday = today.minusDays(today.getDayOfWeek().getValue() - 1);
		YearMonth month = YearMonth.from(today);
		Instant monthStart = startOf(month.atDay(1), zone);
		Instant nextMonthStart = startOf(month.plusMonths(1).atDay(1), zone);

		return new OverviewView(zone.getId(), kpis(now, today, thisMonday, zone), weekly(thisMonday, zone),
				views(appointments.findWindow(startOf(today, zone), startOf(today.plusDays(1), zone),
						List.copyOf(LIVE), null, Pageable.unpaged())),
				views(appointments.findFrom(AppointmentStatus.CONFIRMED, startOf(today.plusDays(1), zone),
						PageRequest.ofSize(NEXT_SESSIONS))),
				new OverviewView.Pending(appointments.countByStatus(AppointmentStatus.PENDING),
						views(appointments.findOldestByStatus(AppointmentStatus.PENDING,
								PageRequest.ofSize(PENDING_SHOWN)))),
				finance(month, now, monthStart, nextMonthStart));
	}

	private OverviewView.Kpis kpis(Instant now, LocalDate today, LocalDate thisMonday, ZoneId zone) {
		long sessionsToday = appointments.countExcluding(startOf(today, zone), startOf(today.plusDays(1), zone),
				NOT_LIVE);
		long thisWeek = appointments.countExcluding(startOf(thisMonday, zone), startOf(thisMonday.plusDays(7), zone),
				NOT_LIVE);
		long prevWeek = appointments.countExcluding(startOf(thisMonday.minusDays(7), zone), startOf(thisMonday, zone),
				NOT_LIVE);
		var counts = appointments.countByStatus(
				List.of(AppointmentStatus.COMPLETED, AppointmentStatus.NO_SHOW),
				now.minus(ATTENDANCE_DAYS, ChronoUnit.DAYS), now);
		long completed = countOf(counts, AppointmentStatus.COMPLETED);
		long noShows = countOf(counts, AppointmentStatus.NO_SHOW);
		long total = completed + noShows;
		int percent = total == 0 ? 100 : (int) Math.round(completed * 100.0 / total);
		var receivable = money(AppointmentStatus.COMPLETED, false, Instant.EPOCH, FAR_FUTURE);
		return new OverviewView.Kpis(sessionsToday, thisWeek, prevWeek,
				new OverviewView.Attendance(percent, noShows, total),
				new OverviewView.Receivable(receivable.cents(), receivable.count()));
	}

	private static long countOf(List<AppointmentRepository.StatusCount> counts, AppointmentStatus status) {
		return counts.stream().filter(c -> c.getStatus() == status).mapToLong(AppointmentRepository.StatusCount::getTotal)
				.findFirst().orElse(0);
	}

	/** 8 semanas, cada uma começando na segunda-feira; uma consulta para todas, agrupadas aqui. */
	private List<OverviewView.Week> weekly(LocalDate thisMonday, ZoneId zone) {
		int weeks = WEEKS_BACK + 1 + WEEKS_AHEAD;
		LocalDate first = thisMonday.minusWeeks(WEEKS_BACK);
		long[] completed = new long[weeks];
		long[] scheduled = new long[weeks];
		var rows = appointments.findSlots(List.of(AppointmentStatus.COMPLETED, AppointmentStatus.CONFIRMED),
				startOf(first, zone), startOf(first.plusWeeks(weeks), zone));
		for (var row : rows) {
			int week = (int) (ChronoUnit.DAYS.between(first, Zones.localDate(row.getAt(), zone)) / 7);
			if (week >= 0 && week < weeks) {
				if (row.getStatus() == AppointmentStatus.COMPLETED) {
					completed[week]++;
				}
				else {
					scheduled[week]++;
				}
			}
		}
		List<OverviewView.Week> out = new ArrayList<>();
		for (int n = 0; n < weeks; n++) {
			out.add(new OverviewView.Week(first.plusWeeks(n).toString(), completed[n], scheduled[n]));
		}
		return out;
	}

	private OverviewView.Finance finance(YearMonth month, Instant now, Instant monthStart, Instant nextMonthStart) {
		return new OverviewView.Finance(month.toString(),
				money(AppointmentStatus.COMPLETED, true, monthStart, nextMonthStart).cents(),
				money(AppointmentStatus.COMPLETED, false, monthStart, nextMonthStart).cents(),
				forecast(now, nextMonthStart).cents());
	}

	private Money forecast(Instant now, Instant nextMonthStart) {
		var sum = appointments.sumOf(AppointmentStatus.CONFIRMED, false, false, now, nextMonthStart);
		return Money.of(sum);
	}

	private Money money(AppointmentStatus status, boolean paid, Instant from, Instant to) {
		return Money.of(appointments.sumOf(status, true, paid, from, to));
	}

	private static Instant startOf(LocalDate date, ZoneId zone) {
		return Zones.toInstant(date, LocalTime.MIDNIGHT, zone);
	}

	private static List<AppointmentView> views(List<Appointment> rows) {
		return rows.stream().map(AppointmentView::of).toList();
	}

	/** Soma de preços em centavos e quantidade de sessões. */
	private record Money(long cents, long count) {

		static Money of(AppointmentRepository.Money sum) {
			BigDecimal amount = sum.getAmount() == null ? BigDecimal.ZERO : sum.getAmount();
			return new Money(amount.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValue(), sum.getTotal());
		}
	}
}
