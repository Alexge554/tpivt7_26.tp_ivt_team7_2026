import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

final class PerformanceExample {
    interface UserRepository {
        String findById(long id);
        List<String> findAllById(List<Long> ids);
    }

    List<String> repeatedQueries(List<Long> ids, UserRepository userRepository) {
        var users = new ArrayList<String>();
        for (long id : ids) {
            users.add(userRepository.findById(id));
        }
        return users;
    }

    List<String> batchQuery(List<Long> ids, UserRepository userRepository) {
        return userRepository.findAllById(ids);
    }

    CompletableFuture<String> blocking(
            CompletableFuture<String> name, CompletableFuture<String> surname) {
        return name.thenApply(value -> {
            return value + surname.join();
        });
    }

    CompletableFuture<String> nonBlocking(
            CompletableFuture<String> name, CompletableFuture<String> surname) {
        return name.thenCombine(surname, String::concat);
    }

    int repeatedSearch(List<String> users, List<String> blocked) {
        List<String> blockedIds = blocked;
        int matches = 0;
        for (String user : users) {
            if (blockedIds.contains(user)) matches++;
        }
        return matches;
    }

    int indexedSearch(List<String> users, List<String> blocked) {
        Set<String> blockedIds = Set.copyOf(blocked);
        int matches = 0;
        for (String user : users) {
            if (blockedIds.contains(user)) matches++;
        }
        return matches;
    }

    int repeatedPattern(List<String> names) {
        int matches = 0;
        for (String name : names) {
            if (Pattern.compile("[A-Z]+").matcher(name).matches()) matches++;
        }
        return matches;
    }

    int reusedPattern(List<String> names) {
        Pattern pattern = Pattern.compile("[A-Z]+");
        int matches = 0;
        for (String name : names) {
            if (pattern.matcher(name).matches()) matches++;
        }
        return matches;
    }

    String concatenation(List<String> names) {
        String result = "";
        for (String name : names) {
            result += name;
        }
        return result;
    }

    String builder(List<String> names) {
        var result = new StringBuilder();
        for (String name : names) {
            result.append(name);
        }
        return result.toString();
    }
}
