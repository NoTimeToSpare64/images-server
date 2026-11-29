package com.example.imageserver.home;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface HomeSlotRepository extends JpaRepository<HomeSlot, String> {

    @Query("select s from HomeSlot s left join fetch s.image")
    List<HomeSlot> findAllWithImage();
}
