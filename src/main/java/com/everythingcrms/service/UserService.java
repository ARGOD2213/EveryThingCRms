package com.everythingcrms.service;
import org.springframework.stereotype.Service;
import com.everythingcrms.entity.UserTest;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

@Service
public class UserService {
    // In-memory practice store (no database). CopyOnWriteArrayList because one
    // UserService object is shared by all request threads; a plain ArrayList can
    // break when two requests add/remove at the same time.
    private final List<UserTest> users = new CopyOnWriteArrayList<>();

    public UserService(){
             users.add(new UserTest(26, "Mahindra", "Male", "123938"));
        users.add(new UserTest(30, "Vyshu", "Female", "378"));
    
    }

    public List<UserTest> getAllUsers(){
        return users;
    }

    public Optional<UserTest> getUserById(String id){
        return users.stream().filter(user -> user.getId().equals(id)).findFirst();
    }

    public UserTest addUser(UserTest user){
        users.add(user);
        return user;
    }

    public Optional<UserTest> updateUserById(String id,UserTest UpdatedUser){

        Optional<UserTest> existingUser = getUserById(id);

        if(existingUser.isPresent()){
          UserTest user = existingUser.get();
          
          user.setAge(UpdatedUser.getAge());
          user.setName(UpdatedUser.getName());
          user.setGender(UpdatedUser.getGender());
          user.setId(UpdatedUser.getId());

          return Optional.of(user);


        }

        return Optional.empty();

       
    }

    public boolean userExists(String id){
        return users.stream().anyMatch(user -> user.getId().equals(id));
    }

    public boolean deleteUserById(String id){
        return users.removeIf(user -> user.getId().equals(id));
    }

}
