package library.auth;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.transaction.annotation.Transactional;

public interface MemberRepository extends JpaRepository<Member, Long> {
    Optional<Member> findByEmail(String email);

    @Modifying
    @Transactional
    @Query(value = """
        insert into member (email, password_hash, role)
        values (:email, :passwordHash, 'ADMIN')
        on conflict (email) do nothing
        """, nativeQuery = true)
    int insertAdminIfAbsent(String email, String passwordHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Member m where m.id = :id")
    Optional<Member> lock(long id);
}
