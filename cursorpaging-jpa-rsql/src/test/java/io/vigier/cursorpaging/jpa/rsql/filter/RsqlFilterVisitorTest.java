package io.vigier.cursorpaging.jpa.rsql.filter;

import cz.jirutka.rsql.parser.RSQLParser;
import io.vigier.cursorpaging.jpa.Filter;
import io.vigier.cursorpaging.jpa.filter.AndFilter;
import io.vigier.cursorpaging.jpa.filter.FilterType;
import io.vigier.cursorpaging.jpa.impl.JpaMetamodelAttributeResolver;
import io.vigier.cursorpaging.jpa.rsql.filter.model.TestMetaModel;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RsqlFilterVisitorTest {

    @Test
    void shouldUseIdentityValueConverterByDefault() {
        final var metaModel = TestMetaModel.init();
        final var resolver = new JpaMetamodelAttributeResolver( metaModel.entityManager()
                .getMetamodel(), metaModel.entityType() );
        final var visitor = new RsqlFilterVisitor( resolver );

        final AndFilter result = (AndFilter) new RSQLParser().parse( "labels.version=in=(1,2);name==John;age==42" )
                .accept( visitor );

        assertThat( result.filters() ).hasSize( 3 );
        final Filter version = (Filter) result.filters()
                .getFirst();
        assertThat( version.attribute()
                .name() ).isEqualTo( "labels.version" );
        assertThat( version.operation() ).isEqualTo( FilterType.EQUAL_TO );
        assertThat( values( version ) ).isEqualTo( List.of( "1", "2" ) );

        final Filter name = (Filter) result.filters()
                .get( 1 );
        assertThat( values( name ) ).isEqualTo( List.of( "John" ) );

        final Filter age = (Filter) result.filters()
                .get( 2 );
        assertThat( values( age ) ).isEqualTo( List.of( 42 ) );
    }

    private static List<Object> values( final Filter filter ) {
        return filter.values()
                .stream()
                .map( v -> (Object) v )
                .toList();
    }
}
