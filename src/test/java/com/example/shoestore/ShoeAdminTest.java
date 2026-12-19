package com.example.shoestore;

import com.example.shoestore.model.Shoe;
import com.example.shoestore.repository.ShoeRepository;
import com.example.shoestore.service.ShoeService;
import com.example.shoestore.service.ShoeIdGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ShoeAdminTest {

    @Test
    void adminCanSaveAnyNonNegativeIntegerPrice() {
        ShoeRepository shoeRepository = mock(ShoeRepository.class);
        MongoTemplate mongoTemplate = mock(MongoTemplate.class);
        ShoeService shoeService = new ShoeService(shoeRepository, mongoTemplate);
        Shoe shoe = new Shoe();
        shoe.setPrice(1234567);
        when(shoeRepository.save(any(Shoe.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Shoe saved = shoeService.saveShoeFromAdmin(shoe, null, null, null, null);

        assertEquals(1234567, saved.getPrice());
        assertNotNull(saved.getId());
        assertFalse(saved.getId().isBlank());
        assertTrue(saved.getId().matches("^[a-z0-9-]+-[a-z0-9]{6}$"));
    }

    @Test
    void adminCannotSaveNegativePrice() {
        ShoeService shoeService = new ShoeService(
                mock(ShoeRepository.class),
                mock(MongoTemplate.class)
        );
        Shoe shoe = new Shoe();
        shoe.setPrice(-1);

        assertThrows(IllegalArgumentException.class,
                () -> shoeService.saveShoeFromAdmin(shoe, null, null, null, null));
    }
}
