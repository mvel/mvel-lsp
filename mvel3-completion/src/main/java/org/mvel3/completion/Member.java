package org.mvel3.completion;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import com.github.javaparser.resolution.declarations.ResolvedMethodLikeDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedReferenceTypeDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedValueDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedFieldDeclaration;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.eclipse.lsp4j.CompletionItem;

/**
 * Names a type or a member of a type, in a way that can be written down: a completion item carries
 * it to the editor and back, and the source of the member is found with it.
 *
 * @param type           the qualified name of the type, {@code java.util.Map.Entry}
 * @param name           the name of the member, or null for the type itself
 * @param parameterTypes the simple names of the parameter types, or null if the member is no method
 */
record Member(String type, String name, List<String> parameterTypes) {

    private static final String TYPE = "type";
    private static final String NAME = "name";
    private static final String PARAMETERS = "parameters";

    static Member of(ResolvedReferenceTypeDeclaration type) {
        return new Member(type.getQualifiedName(), null, null);
    }

    static Member of(ResolvedFieldDeclaration field) {
        try {
            return new Member(field.declaringType().getQualifiedName(), field.getName(), null);
        } catch (RuntimeException e) {
            return null; // there is a type in it that is not known
        }
    }

    static Member of(ResolvedMethodLikeDeclaration method) {
        try {
            List<String> types = new ArrayList<>();
            for (int i = 0; i < method.getNumberOfParams(); i++) {
                types.add(Sources.simpleName(((ResolvedValueDeclaration) method.getParam(i)).getType().describe()));
            }
            return new Member(method.declaringType().getQualifiedName(), method.getName(), types);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Puts this into an item that is offered, so that more can be told about it when it is selected. */
    void describe(CompletionItem item) {
        JsonObject data = new JsonObject();
        data.addProperty(TYPE, type);
        if (name != null) {
            data.addProperty(NAME, name);
        }
        if (parameterTypes != null) {
            JsonArray types = new JsonArray();
            parameterTypes.forEach(types::add);
            data.add(PARAMETERS, types);
        }
        item.setData(data);
    }

    /** What {@link #describe} has put into an item, or null. */
    static Member of(CompletionItem item) {
        if (!(item.getData() instanceof JsonObject data) || !data.has(TYPE)) {
            return null;
        }
        List<String> types = !data.has(PARAMETERS) ? null
                : Stream.iterate(0, i -> i < data.getAsJsonArray(PARAMETERS).size(), i -> i + 1)
                        .map(data.getAsJsonArray(PARAMETERS)::get).map(JsonElement::getAsString).toList();
        return new Member(data.get(TYPE).getAsString(), data.has(NAME) ? data.get(NAME).getAsString() : null, types);
    }
}
