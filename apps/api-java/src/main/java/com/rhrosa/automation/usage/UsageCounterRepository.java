package com.rhrosa.automation.usage;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UsageCounterRepository extends JpaRepository<UsageCounter, UsageCounter.Key> {

	/** Soma de todos os canais da empresa num mês, por categoria. */
	interface CategoryTotal {
		BillableCategory getCategory();

		long getDelivered();

		long getFree();

		long getCost();
	}

	@Query("select u.id.category as category, sum(u.deliveredCount) as delivered, sum(u.freeCount) as free, "
			+ "sum(u.estimatedCostCents) as cost from UsageCounter u where u.id.period = :period "
			+ "group by u.id.category order by u.id.category")
	List<CategoryTotal> totalsOf(@Param("period") String period);
}
