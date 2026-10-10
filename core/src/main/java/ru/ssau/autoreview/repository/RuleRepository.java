package ru.ssau.autoreview.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import ru.ssau.autoreview.entity.Rule;

public interface RuleRepository extends  JpaRepository<Rule, String>{

}
