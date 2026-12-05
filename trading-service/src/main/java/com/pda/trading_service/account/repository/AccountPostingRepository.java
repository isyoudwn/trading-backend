package com.pda.trading_service.account.repository;

import com.pda.trading_service.account.domain.AccountPosting;
import com.pda.trading_service.account.domain.PostingType;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AccountPostingRepository extends JpaRepository<AccountPosting, Long> {

    boolean existsBySourceKey(String sourceKey);

    Optional<AccountPosting> findBySourceKey(String sourceKey);

    boolean existsByOrderIdAndPostingTypeIn(Long orderId, Collection<PostingType> postingTypes);

    Page<AccountPosting> findAllByAccountIdOrderByIdDesc(Long accountId, Pageable pageable);
}
