package com.hotel.repository;

import com.hotel.entity.BannedWord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface BannedWordRepository extends JpaRepository<BannedWord, Long> {

    List<BannedWord> findAllByOrderByCreatedAtDesc();

    Optional<BannedWord> findByWordAndKind(String word, BannedWord.Kind kind);
}
