package com.pulseops.probe;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ProbeRunRepository extends JpaRepository<ProbeRunEntity, Long> {
    List<ProbeRunEntity> findTop20ByOrderByCheckedAtDesc();
}