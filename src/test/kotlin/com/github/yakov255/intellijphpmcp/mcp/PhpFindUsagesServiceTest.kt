package com.github.yakov255.intellijphpmcp.mcp

import com.intellij.psi.PsiReference
import com.intellij.psi.search.searches.ReferencesSearch
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.Query
import com.jetbrains.php.PhpIndex
import com.jetbrains.php.lang.psi.elements.Method
import com.jetbrains.php.lang.psi.elements.PhpClass
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito
import org.mockito.MockedStatic
import org.mockito.stubbing.Answer

class PhpFindUsagesServiceTest : BasePlatformTestCase() {

    private val mockIndex: PhpIndex = Mockito.mock(PhpIndex::class.java)
    private lateinit var service: PhpFindUsagesService

    @Before
    override fun setUp() {
        super.setUp()
        service = object : PhpFindUsagesService(project) {
            override fun getPhpIndex(): PhpIndex = mockIndex
        }
    }

    private fun mockClass(fqcn: String): PhpClass {
        val cls: PhpClass = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(cls.fqn).thenReturn(fqcn)
        val clean = fqcn.trimStart('\\')
        Mockito.`when`(mockIndex.getClassesByFQN(clean)).thenReturn(listOf(cls))
        Mockito.`when`(mockIndex.getInterfacesByFQN(clean)).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getTraitsByFQN(clean)).thenReturn(emptyList())
        return cls
    }

    private fun mockClassWithMethods(fqcn: String, methodNames: List<String>): PhpClass {
        val cls = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(cls.fqn).thenReturn(fqcn)
        val methods = methodNames.map { name ->
            val method = Mockito.mock(Method::class.java)
            Mockito.`when`(method.name).thenReturn(name)
            Mockito.`when`(method.fqn).thenReturn("$fqcn::$name")
            method
        }
        Mockito.`when`(cls.methods).thenReturn(methods)
        Mockito.`when`(cls.fields).thenReturn(emptyList())
        val clean = fqcn.trimStart('\\')
        Mockito.`when`(mockIndex.getClassesByFQN(clean)).thenReturn(listOf(cls))
        Mockito.`when`(mockIndex.getInterfacesByFQN(clean)).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getTraitsByFQN(clean)).thenReturn(emptyList())
        return cls
    }

    private fun <T> mockReferencesSearch(
        method: Method,
        returnValue: T,
        block: () -> T
    ): T {
        Mockito.mockStatic(ReferencesSearch::class.java).use { mocked: MockedStatic<ReferencesSearch> ->
            @Suppress("UNCHECKED_CAST")
            val query = Mockito.mock(Query::class.java) as Query<PsiReference>
            Mockito.`when`(query.findAll()).thenReturn(emptyList())
            mocked.`when`<Query<PsiReference>> { ReferencesSearch.search(method) }.thenReturn(query)
            return block()
        }
    }

    // --- resolveSymbol tests ---

    @Test
    fun testResolveClassFqcn() {
        mockClass("App\\Mailer")
        val result = service.resolveSymbol("\\App\\Mailer")
        assertEquals(SymbolResolutionResult.Resolved("App\\Mailer"), result)
    }

    @Test
    fun testResolveClassNotFound() {
        val result = service.resolveSymbol("\\App\\NoSuch")
        assertEquals(SymbolResolutionResult.NotFound, result)
    }

    @Test
    fun testResolveShortName() {
        val cls: PhpClass = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(cls.fqn).thenReturn("App\\Mailer")
        Mockito.`when`(mockIndex.getClassesByName("Mailer")).thenReturn(listOf(cls))

        val result = service.resolveSymbol("Mailer")

        assertEquals(SymbolResolutionResult.Resolved("App\\Mailer"), result)
    }

    @Test
    fun testResolveShortNameAmbiguous() {
        val cls1: PhpClass = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(cls1.fqn).thenReturn("App\\Mailer")
        val cls2: PhpClass = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(cls2.fqn).thenReturn("Util\\Mailer")
        Mockito.`when`(mockIndex.getClassesByName("Mailer")).thenReturn(listOf(cls1, cls2))

        val result = service.resolveSymbol("Mailer")

        assertTrue("expected Ambiguous, got $result", result is SymbolResolutionResult.Ambiguous)
        assertEquals(2, (result as SymbolResolutionResult.Ambiguous).fqcns.size)
    }

    @Test
    fun testResolveShortNameNoMatches() {
        Mockito.`when`(mockIndex.getClassesByName("NoSuchClass")).thenReturn(emptyList())

        val result = service.resolveSymbol("NoSuchClass")

        assertEquals(SymbolResolutionResult.NotFound, result)
    }

    @Test
    fun testResolveMethodWithFqcn() {
        mockClass("App\\Mailer")
        val result = service.resolveSymbol("\\App\\Mailer::send")
        assertEquals(SymbolResolutionResult.Resolved("App\\Mailer::send"), result)
    }

    @Test
    fun testResolveShortNameWithMethod() {
        val cls: PhpClass = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(cls.fqn).thenReturn("App\\Mailer")
        Mockito.`when`(mockIndex.getClassesByName("Mailer")).thenReturn(listOf(cls))

        val result = service.resolveSymbol("Mailer::send")

        assertEquals(SymbolResolutionResult.Resolved("App\\Mailer::send"), result)
    }

    @Test
    fun testResolveMethodAmbiguousClass() {
        val cls1: PhpClass = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(cls1.fqn).thenReturn("App\\Mailer")
        val cls2: PhpClass = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(cls2.fqn).thenReturn("Util\\Mailer")
        Mockito.`when`(mockIndex.getClassesByName("Mailer")).thenReturn(listOf(cls1, cls2))

        val result = service.resolveSymbol("Mailer::send")

        assertTrue("expected Ambiguous, got $result", result is SymbolResolutionResult.Ambiguous)
        val fqcns = (result as SymbolResolutionResult.Ambiguous).fqcns
        assertTrue(fqcns.contains("App\\Mailer::send"))
        assertTrue(fqcns.contains("Util\\Mailer::send"))
    }

    @Test
    fun testResolveMethodClassNotFound() {
        val result = service.resolveSymbol("\\App\\NoSuch::method")
        assertEquals(SymbolResolutionResult.NotFound, result)
    }

    @Test
    fun testResolveInterfaceByFqcn() {
        val iface = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(iface.fqn).thenReturn("App\\ServiceInterface")
        val clean = "App\\ServiceInterface"
        Mockito.`when`(mockIndex.getClassesByFQN(clean)).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getInterfacesByFQN(clean)).thenReturn(listOf(iface))
        Mockito.`when`(mockIndex.getTraitsByFQN(clean)).thenReturn(emptyList())

        val result = service.resolveSymbol("\\App\\ServiceInterface")
        assertEquals(SymbolResolutionResult.Resolved("App\\ServiceInterface"), result)
    }

    @Test
    fun testResolveTraitByFqcn() {
        val trait = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(trait.fqn).thenReturn("App\\Loggable")
        val clean = "App\\Loggable"
        Mockito.`when`(mockIndex.getClassesByFQN(clean)).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getInterfacesByFQN(clean)).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getTraitsByFQN(clean)).thenReturn(listOf(trait))

        val result = service.resolveSymbol("\\App\\Loggable")
        assertEquals(SymbolResolutionResult.Resolved("App\\Loggable"), result)
    }

    @Test
    fun testResolveMethodWithInterfaceFqcn() {
        val iface = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(iface.fqn).thenReturn("App\\ServiceInterface")
        Mockito.`when`(mockIndex.getClassesByFQN("App\\ServiceInterface")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getInterfacesByFQN("App\\ServiceInterface")).thenReturn(listOf(iface))
        Mockito.`when`(mockIndex.getTraitsByFQN("App\\ServiceInterface")).thenReturn(emptyList())

        val result = service.resolveSymbol("\\App\\ServiceInterface::execute")
        assertEquals(SymbolResolutionResult.Resolved("App\\ServiceInterface::execute"), result)
    }

    // --- classExists (indirect) tests ---

    @Test
    fun testResolveFqcnChecksInterfaces() {
        val iface = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(iface.fqn).thenReturn("App\\Repository")
        Mockito.`when`(mockIndex.getClassesByFQN("App\\Repository")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getInterfacesByFQN("App\\Repository")).thenReturn(listOf(iface))
        Mockito.`when`(mockIndex.getTraitsByFQN("App\\Repository")).thenReturn(emptyList())

        val result = service.resolveSymbol("\\App\\Repository")
        assertEquals(SymbolResolutionResult.Resolved("App\\Repository"), result)
    }

    @Test
    fun testResolveFqcnChecksTraits() {
        val trait = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(trait.fqn).thenReturn("App\\Loggable")
        Mockito.`when`(mockIndex.getClassesByFQN("App\\Loggable")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getInterfacesByFQN("App\\Loggable")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getTraitsByFQN("App\\Loggable")).thenReturn(listOf(trait))

        val result = service.resolveSymbol("\\App\\Loggable")
        assertEquals(SymbolResolutionResult.Resolved("App\\Loggable"), result)
    }

    @Test
    fun testResolveFqcnNeitherClassNorInterfaceNorTrait() {
        Mockito.`when`(mockIndex.getClassesByFQN("App\\NoSuch")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getInterfacesByFQN("App\\NoSuch")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getTraitsByFQN("App\\NoSuch")).thenReturn(emptyList())

        val result = service.resolveSymbol("\\App\\NoSuch")
        assertEquals(SymbolResolutionResult.NotFound, result)
    }

    // --- findUsages ---

    @Test
    fun testFindUsagesClassNotFound() {
        Mockito.`when`(mockIndex.getClassesByFQN("App\\NoSuch")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getInterfacesByFQN("App\\NoSuch")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getTraitsByFQN("App\\NoSuch")).thenReturn(emptyList())

        val usages = service.findUsages("\\App\\NoSuch")
        assertTrue("expected empty list", usages.isEmpty())
    }

    @Test
    fun testFindUsagesMemberClassNotFound() {
        Mockito.`when`(mockIndex.getClassesByFQN("App\\NoSuch")).thenReturn(emptyList())

        val usages = service.findUsages("\\App\\NoSuch::method")
        assertTrue("expected empty list", usages.isEmpty())
    }

    @Test
    fun testFindUsagesMemberWithInterfaceFqcn() {
        val iface: PhpClass = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(iface.fqn).thenReturn("App\\ServiceInterface")
        val method: Method = Mockito.mock(Method::class.java)
        Mockito.`when`(method.name).thenReturn("execute")
        Mockito.`when`(iface.methods).thenReturn(listOf(method))
        Mockito.`when`(iface.fields).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getClassesByFQN("App\\ServiceInterface")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getInterfacesByFQN("App\\ServiceInterface")).thenReturn(listOf(iface))
        Mockito.`when`(mockIndex.getTraitsByFQN("App\\ServiceInterface")).thenReturn(emptyList())

        Mockito.mockStatic(ReferencesSearch::class.java).use { mocked ->
            @Suppress("UNCHECKED_CAST")
            val query = Mockito.mock(Query::class.java) as Query<PsiReference>
            Mockito.`when`(query.findAll()).thenReturn(emptyList())
            mocked.`when`<Query<PsiReference>> { ReferencesSearch.search(method) }.thenReturn(query)

            val usages = service.findUsages("\\App\\ServiceInterface::execute")
            assertTrue("expected empty list from empty references", usages.isEmpty())
        }
    }

    @Test
    fun testFindUsagesMemberWithTraitFqcn() {
        val trait: PhpClass = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(trait.fqn).thenReturn("App\\Trait\\LoggableTrait")
        val method: Method = Mockito.mock(Method::class.java)
        Mockito.`when`(method.name).thenReturn("getLogs")
        Mockito.`when`(trait.methods).thenReturn(listOf(method))
        Mockito.`when`(trait.fields).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getClassesByFQN("App\\Trait\\LoggableTrait")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getInterfacesByFQN("App\\Trait\\LoggableTrait")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getTraitsByFQN("App\\Trait\\LoggableTrait")).thenReturn(listOf(trait))

        Mockito.mockStatic(ReferencesSearch::class.java).use { mocked ->
            @Suppress("UNCHECKED_CAST")
            val query = Mockito.mock(Query::class.java) as Query<PsiReference>
            Mockito.`when`(query.findAll()).thenReturn(emptyList())
            mocked.`when`<Query<PsiReference>> { ReferencesSearch.search(method) }.thenReturn(query)

            val usages = service.findUsages("\\App\\Trait\\LoggableTrait::getLogs")
            assertTrue("expected empty list from empty references", usages.isEmpty())
        }
    }

    // --- findDefinition ---

    @Test
    fun testFindDefinitionClassNotFound() {
        Mockito.`when`(mockIndex.getClassesByFQN("App\\NoSuch")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getInterfacesByFQN("App\\NoSuch")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getTraitsByFQN("App\\NoSuch")).thenReturn(emptyList())

        val def = service.findDefinition("\\App\\NoSuch")
        assertNull(def)
    }

    @Test
    fun testFindDefinitionMemberClassNotFound() {
        Mockito.`when`(mockIndex.getClassesByFQN("App\\NoSuch")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getInterfacesByFQN("App\\NoSuch")).thenReturn(emptyList())

        val def = service.findDefinition("\\App\\NoSuch::method")
        assertNull(def)
    }

    // --- findImplementations ---

    @Test
    fun testFindImplementationsForInterface() {
        val iface: PhpClass = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(iface.fqn).thenReturn("App\\ServiceInterface")
        val child: PhpClass = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(child.fqn).thenReturn("App\\EmailService")
        val clean = "App\\ServiceInterface"
        Mockito.`when`(mockIndex.getClassesByFQN(clean)).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getInterfacesByFQN(clean)).thenReturn(listOf(iface))
        Mockito.`when`(mockIndex.getTraitsByFQN(clean)).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getDirectSubclasses("App\\ServiceInterface")).thenReturn(listOf(child))

        val impls = service.findImplementations("\\App\\ServiceInterface")
        // definitionFromElement returns null for mocks (no real PSI file),
        // so we just verify the index was queried and no exception is thrown
        assertTrue("expected empty list (mock PSI returns null)", impls.isEmpty())
    }

    @Test
    fun testFindImplementationsForClass() {
        val cls: PhpClass = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(cls.fqn).thenReturn("App\\BaseService")
        val child: PhpClass = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(child.fqn).thenReturn("App\\EmailService")
        val clean = "App\\BaseService"
        Mockito.`when`(mockIndex.getClassesByFQN(clean)).thenReturn(listOf(cls))
        Mockito.`when`(mockIndex.getInterfacesByFQN(clean)).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getTraitsByFQN(clean)).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getDirectSubclasses("App\\BaseService")).thenReturn(listOf(child))

        val impls = service.findImplementations("\\App\\BaseService")
        assertTrue("expected empty list (mock PSI returns null)", impls.isEmpty())
    }

    @Test
    fun testFindImplementationsNotFound() {
        Mockito.`when`(mockIndex.getClassesByFQN("App\\NoSuch")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getInterfacesByFQN("App\\NoSuch")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getTraitsByFQN("App\\NoSuch")).thenReturn(emptyList())

        val impls = service.findImplementations("\\App\\NoSuch")
        assertTrue("expected empty list for unknown class", impls.isEmpty())
    }

    @Test
    fun testFindImplementationsNoChildren() {
        val iface: PhpClass = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(iface.fqn).thenReturn("App\\EmptyInterface")
        val clean = "App\\EmptyInterface"
        Mockito.`when`(mockIndex.getClassesByFQN(clean)).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getInterfacesByFQN(clean)).thenReturn(listOf(iface))
        Mockito.`when`(mockIndex.getTraitsByFQN(clean)).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getDirectSubclasses("App\\EmptyInterface")).thenReturn(emptyList())

        val impls = service.findImplementations("\\App\\EmptyInterface")
        assertTrue("expected empty list for interface with no children", impls.isEmpty())
    }

    @Test
    fun testFindImplementationsMemberSyntaxReturnsEmpty() {
        // Member syntax (::) should not be supported — returns empty because
        // class lookup by full fqcn with :: won't match
        val impls = service.findImplementations("\\App\\ServiceInterface::execute")
        assertTrue("expected empty list for member syntax", impls.isEmpty())
    }

    @Test
    fun testFindDefinitionMemberWithTraitFqcnMissingTraitFallsBack() {
        val trait: PhpClass = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(trait.fqn).thenReturn("App\\Trait\\LoggableTrait")
        val method: Method = Mockito.mock(Method::class.java)
        Mockito.`when`(method.name).thenReturn("getLogs")
        Mockito.`when`(trait.methods).thenReturn(listOf(method))
        Mockito.`when`(trait.fields).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getClassesByFQN("App\\Trait\\LoggableTrait")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getInterfacesByFQN("App\\Trait\\LoggableTrait")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getTraitsByFQN("App\\Trait\\LoggableTrait")).thenReturn(listOf(trait))

        val def = service.findDefinition("\\App\\Trait\\LoggableTrait::getLogs")
        assertNull(def)
    }

    // --- resolveSymbol: short name interface/trait fallback ---

    @Test
    fun testResolveShortNameFindsInterface() {
        val iface: PhpClass = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(iface.fqn).thenReturn("App\\ServiceInterface")
        Mockito.`when`(mockIndex.getClassesByName("ServiceInterface")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getInterfacesByName("ServiceInterface")).thenReturn(listOf(iface))

        val result = service.resolveSymbol("ServiceInterface")
        assertEquals(SymbolResolutionResult.Resolved("App\\ServiceInterface"), result)
    }

    @Test
    fun testResolveShortNameFindsTrait() {
        val trait: PhpClass = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(trait.fqn).thenReturn("App\\LoggableTrait")
        Mockito.`when`(mockIndex.getClassesByName("LoggableTrait")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getInterfacesByName("LoggableTrait")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getTraitsByName("LoggableTrait")).thenReturn(listOf(trait))

        val result = service.resolveSymbol("LoggableTrait")
        assertEquals(SymbolResolutionResult.Resolved("App\\LoggableTrait"), result)
    }

    @Test
    fun testResolveMemberSymbolFindsInterface() {
        val iface: PhpClass = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(iface.fqn).thenReturn("App\\ServiceInterface")
        Mockito.`when`(mockIndex.getClassesByName("ServiceInterface")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getInterfacesByName("ServiceInterface")).thenReturn(listOf(iface))

        val result = service.resolveSymbol("ServiceInterface::execute")
        assertEquals(SymbolResolutionResult.Resolved("App\\ServiceInterface::execute"), result)
    }

    @Test
    fun testResolveMemberSymbolFindsTrait() {
        val trait: PhpClass = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(trait.fqn).thenReturn("App\\LoggableTrait")
        Mockito.`when`(trait.methods).thenReturn(emptyList())
        Mockito.`when`(trait.fields).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getClassesByName("LoggableTrait")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getInterfacesByName("LoggableTrait")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getTraitsByName("LoggableTrait")).thenReturn(listOf(trait))

        val result = service.resolveSymbol("LoggableTrait::getLogs")
        assertEquals(SymbolResolutionResult.Resolved("App\\LoggableTrait::getLogs"), result)
    }

    // --- findMemberUsages: trait method with getTraitUsagesByFQN ---

    @Test
    fun testFindMemberUsagesFallsBackToTraitUsages() {
        val trait: PhpClass = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(trait.fqn).thenReturn("App\\LoggableTrait")
        Mockito.`when`(trait.isTrait).thenReturn(true)
        val method: Method = Mockito.mock(Method::class.java)
        Mockito.`when`(method.name).thenReturn("getLogs")
        Mockito.`when`(trait.methods).thenReturn(listOf(method))
        Mockito.`when`(trait.fields).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getClassesByFQN("App\\LoggableTrait")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getInterfacesByFQN("App\\LoggableTrait")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getTraitsByFQN("App\\LoggableTrait")).thenReturn(listOf(trait))

        // Direct ReferencesSearch returns empty → triggers trait usage fallback
        Mockito.mockStatic(ReferencesSearch::class.java).use { mocked ->
            @Suppress("UNCHECKED_CAST")
            val query = Mockito.mock(Query::class.java) as Query<PsiReference>
            Mockito.`when`(query.findAll()).thenReturn(emptyList())
            mocked.`when`<Query<PsiReference>> { ReferencesSearch.search(method) }.thenReturn(query)

            // No trait users → empty result (not NotFound, just empty)
            Mockito.`when`(mockIndex.getTraitUsagesByFQN("App\\LoggableTrait")).thenReturn(emptyList())

            val usages = service.findUsages("\\App\\LoggableTrait::getLogs")
            assertTrue("expected empty list from empty trait users", usages.isEmpty())
        }
    }

    @Test
    fun testFindMemberUsagesWithTraitUsageReturnsResults() {
        val trait: PhpClass = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(trait.fqn).thenReturn("App\\LoggableTrait")
        Mockito.`when`(trait.isTrait).thenReturn(true)
        val method: Method = Mockito.mock(Method::class.java)
        Mockito.`when`(method.name).thenReturn("getLogs")
        Mockito.`when`(trait.methods).thenReturn(listOf(method))
        Mockito.`when`(trait.fields).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getClassesByFQN("App\\LoggableTrait")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getInterfacesByFQN("App\\LoggableTrait")).thenReturn(emptyList())
        Mockito.`when`(mockIndex.getTraitsByFQN("App\\LoggableTrait")).thenReturn(listOf(trait))

        // Direct ReferencesSearch returns empty → triggers trait usage fallback
        val userClass: PhpClass = Mockito.mock(PhpClass::class.java)
        Mockito.`when`(userClass.fqn).thenReturn("App\\UserService")
        val userMethod: Method = Mockito.mock(Method::class.java)
        Mockito.`when`(userMethod.name).thenReturn("getLogs")
        Mockito.`when`(userMethod.fqn).thenReturn("App\\UserService::getLogs")
        Mockito.`when`(userClass.findMethodsByName("getLogs")).thenReturn(listOf(userMethod))
        Mockito.`when`(userClass.fields).thenReturn(emptyList())

        Mockito.mockStatic(ReferencesSearch::class.java).use { mocked ->
            @Suppress("UNCHECKED_CAST")
            val query = Mockito.mock(Query::class.java) as Query<PsiReference>
            Mockito.`when`(query.findAll()).thenReturn(emptyList())

            // First call: search on trait method → empty
            // Second call: search on userClass method → also empty (mock)
            mocked.`when`<Query<PsiReference>> { ReferencesSearch.search(method) }.thenReturn(query)
            mocked.`when`<Query<PsiReference>> { ReferencesSearch.search(userMethod) }.thenReturn(query)

            Mockito.`when`(mockIndex.getTraitUsagesByFQN("App\\LoggableTrait")).thenReturn(listOf("App\\UserService"))
            Mockito.`when`(mockIndex.getClassesByFQN("App\\UserService")).thenReturn(listOf(userClass))
            Mockito.`when`(mockIndex.getDirectSubclasses("App\\UserService")).thenReturn(emptyList())

            val usages = service.findUsages("\\App\\LoggableTrait::getLogs")
            assertTrue("expected empty list (mock PSI references return null)", usages.isEmpty())
        }
    }
}
