package com.arsh.splitwise.settlement.repository;

import com.arsh.splitwise.groups.entity.Group;
import com.arsh.splitwise.settlement.entity.Settlement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SettlementRepository extends JpaRepository<Settlement, Long> {

    List<Settlement> findByGroupOrderByCreatedAtDesc(Group group);
}